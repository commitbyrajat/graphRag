"""Run inside the pinned LightRAG image: python /app/lightrag_runtime/test_tls.py."""

import asyncio
from datetime import datetime, timedelta, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import ipaddress
import json
import os
from pathlib import Path
import ssl
import subprocess
import sys
import tempfile
import threading
import unittest


async def worker():
    from start_lightrag import install_tls_override

    install_tls_override()
    import aiohttp
    import httpx
    from lightrag.llm.openai import create_openai_async_client
    from lightrag.rerank import generic_rerank_api

    endpoint = os.environ["TEST_REQUEST_URL"]
    results = {}

    async def observe(name, call):
        try:
            await call()
            results[name] = "ok"
        except Exception as error:
            causes = []
            while error is not None and id(error) not in causes:
                causes.append(id(error))
                if "certificate" in str(error).lower():
                    results[name] = "certificate rejected"
                    return
                error = error.__cause__ or error.__context__
            results[name] = "unexpected failure"

    async with create_openai_async_client(api_key="test-only", base_url=endpoint + "/v1") as client:
        await observe("chat", lambda: client.chat.completions.create(
            model="test", messages=[{"role": "user", "content": "hello"}]))
        await observe("embedding", lambda: client.embeddings.create(model="test", input=["hello"]))

    # Exercise the actual rerank HTTP implementation without retry delays on
    # intentional certificate failures.
    await observe("rerank", lambda: generic_rerank_api.__wrapped__(
        query="hello", documents=["hello"], model="test",
        base_url=endpoint + "/rerank", api_key="test-only", timeout=3))

    if all(value == "ok" for value in results.values()):
        async with httpx.AsyncClient(base_url=endpoint) as client:
            results["httpx_redirect"] = (await client.get("/redirect")).status_code
        async with aiohttp.ClientSession() as session:
            async with session.get(endpoint + "/redirect") as response:
                results["aiohttp_redirect"] = response.status
    print(json.dumps(results))


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def do_GET(self):
        self.reply()

    def do_POST(self):
        self.rfile.read(int(self.headers.get("Content-Length", "0")))
        self.reply()

    def reply(self):
        if self.path == "/redirect":
            self.send_response(302)
            self.send_header("Location", f"https://localhost:{self.server.server_port}/probe")
            self.end_headers()
            return
        if self.path == "/v1/chat/completions":
            body = {"id": "test", "object": "chat.completion", "created": 1, "model": "test",
                    "choices": [{"index": 0, "finish_reason": "stop",
                                 "message": {"role": "assistant", "content": "ok"}}]}
        elif self.path == "/v1/embeddings":
            body = {"object": "list", "model": "test", "data": [
                {"object": "embedding", "index": 0, "embedding": [0.1, 0.2]}]}
        elif self.path == "/rerank":
            body = {"results": [{"index": 0, "relevance_score": 0.9}]}
        else:
            body = {"ok": True}
        encoded = json.dumps(body).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(encoded)))
        self.end_headers()
        self.wfile.write(encoded)


class TlsOverrideTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        from cryptography import x509
        from cryptography.hazmat.primitives import hashes, serialization
        from cryptography.hazmat.primitives.asymmetric import rsa
        from cryptography.x509.oid import NameOID

        cls.directory = tempfile.TemporaryDirectory()
        key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
        subject = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, "localhost")])
        now = datetime.now(timezone.utc)
        certificate = (x509.CertificateBuilder().subject_name(subject).issuer_name(subject)
                       .public_key(key.public_key()).serial_number(x509.random_serial_number())
                       .not_valid_before(now - timedelta(minutes=1))
                       .not_valid_after(now + timedelta(days=1))
                       .add_extension(x509.SubjectAlternativeName([
                           x509.DNSName("localhost"), x509.IPAddress(ipaddress.ip_address("127.0.0.1"))]), False)
                       .sign(key, hashes.SHA256()))
        cert_path = Path(cls.directory.name) / "cert.pem"
        key_path = Path(cls.directory.name) / "key.pem"
        cert_path.write_bytes(certificate.public_bytes(serialization.Encoding.PEM))
        key_path.write_bytes(key.private_bytes(serialization.Encoding.PEM,
                                             serialization.PrivateFormat.PKCS8,
                                             serialization.NoEncryption()))
        cls.server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        context.load_cert_chain(cert_path, key_path)
        cls.server.socket = context.wrap_socket(cls.server.socket, server_side=True)
        cls.thread = threading.Thread(target=cls.server.serve_forever, daemon=True)
        cls.thread.start()

    @classmethod
    def tearDownClass(cls):
        cls.server.shutdown()
        cls.server.server_close()
        cls.thread.join(timeout=5)
        cls.directory.cleanup()

    def run_worker(self, verify, host="127.0.0.1"):
        target = f"https://127.0.0.1:{self.server.server_port}"
        env = dict(os.environ, LIGHTRAG_LITELLM_SSL_VERIFY=verify,
                   LLM_BINDING_HOST=target + "/v1", EMBEDDING_BINDING_HOST=target + "/v1",
                   RERANK_BINDING_HOST=target + "/rerank",
                   TEST_REQUEST_URL=f"https://{host}:{self.server.server_port}",
                   NO_PROXY="127.0.0.1,localhost")
        result = subprocess.run([sys.executable, __file__, "--worker"], env=env,
                                capture_output=True, text=True, timeout=30)
        self.assertEqual(result.returncode, 0, result.stderr)
        return json.loads(result.stdout)

    def test_false_allows_self_signed_chat_embeddings_and_rerank_without_redirects(self):
        result = self.run_worker("false")
        self.assertEqual({name: result[name] for name in ("chat", "embedding", "rerank")},
                         {name: "ok" for name in ("chat", "embedding", "rerank")})
        self.assertEqual(result["httpx_redirect"], 302)
        self.assertEqual(result["aiohttp_redirect"], 302)

    def test_true_keeps_certificate_verification_enabled(self):
        self.assertEqual(self.run_worker("true"),
                         {name: "certificate rejected" for name in ("chat", "embedding", "rerank")})

    def test_false_keeps_other_origins_verified(self):
        self.assertEqual(self.run_worker("false", host="localhost"),
                         {name: "certificate rejected" for name in ("chat", "embedding", "rerank")})


if __name__ == "__main__":
    if sys.argv[1:] == ["--worker"]:
        asyncio.run(worker())
    else:
        unittest.main()
