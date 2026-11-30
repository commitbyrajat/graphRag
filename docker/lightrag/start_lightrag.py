"""Startup adapter for the pinned LightRAG image's outgoing model TLS clients.

LightRAG v1.5.8 has no environment-only switch for certificate verification.
This adapter uses HTTPX's verify=False and aiohttp's ssl=False only for the
configured chat, embedding, and reranking HTTPS origins.
"""

import functools
import os
from pathlib import Path
import runpy
import sys
from urllib.parse import urlsplit


def _https_origin(url):
    parsed = urlsplit(str(url))
    if parsed.scheme.lower() != "https" or parsed.hostname is None:
        return None
    return parsed.hostname.lower(), parsed.port or 443


def install_tls_override():
    flag = os.getenv("LIGHTRAG_LITELLM_SSL_VERIFY", "true").strip().lower()
    if flag in {"true", "1", "yes", "on"}:
        return
    if flag not in {"false", "0", "no", "off"}:
        raise ValueError("LIGHTRAG_LITELLM_SSL_VERIFY must be true or false")

    origins = {
        origin
        for name in ("LLM_BINDING_HOST", "EMBEDDING_BINDING_HOST", "RERANK_BINDING_HOST")
        if (origin := _https_origin(os.getenv(name, ""))) is not None
    }
    if not origins:
        return

    import aiohttp
    import httpx

    original_init = httpx.AsyncClient.__init__

    @functools.wraps(original_init)
    def init(self, *args, **kwargs):
        if _https_origin(kwargs.get("base_url", "")) in origins:
            kwargs["verify"] = False
            # Keep the unverified client on its configured endpoint.
            kwargs["follow_redirects"] = False
        original_init(self, *args, **kwargs)

    httpx.AsyncClient.__init__ = init

    original_request = aiohttp.ClientSession._request

    @functools.wraps(original_request)
    async def request(self, method, str_or_url, **kwargs):
        if _https_origin(str_or_url) in origins:
            kwargs["ssl"] = False
            kwargs["allow_redirects"] = False
        return await original_request(self, method, str_or_url, **kwargs)

    aiohttp.ClientSession._request = request
    print(
        "LightRAG TLS: certificate verification disabled for configured model HTTPS origins; redirects disabled.",
        file=sys.stderr,
    )


if __name__ == "__main__":
    # Preserve `python -m` package lookup from the image's /app directory.
    sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
    install_tls_override()
    runpy.run_module("lightrag.api.lightrag_server", run_name="__main__")
