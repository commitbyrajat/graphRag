# GraphRAG API and LightRAG stack

The Java application exposes a Spring Boot REST API for LightRAG. Its request
flow is **controller → service → LightRAG HTTP client**. Java connects only to
LightRAG using its base URL, API key, and timeouts. LightRAG owns document
processing, model calls, graph/vector storage, and indexing state.

## Run the Spring Boot API

The application uses Spring Boot 4.2.0, Jackson 3, and Springdoc 3.2.1.
Use JDK 25 and Maven 3.9+. The Maven build targets Java 25. Start the LightRAG
stack as described below, then configure the Java application in a separate terminal:

```bash
export LIGHTRAG_BASE_URL=http://127.0.0.1:9621
export LIGHTRAG_API_KEY='replace-with-LIGHTRAG_API_KEY-from-your-local-.env'
mvn spring-boot:run
```

Spring Boot does not automatically load the Compose `.env` file. Export only the
LightRAG settings needed by this process, or provide equivalent Spring Boot
configuration. Its `application.yml` does not contain LiteLLM, Ollama, Neo4j,
or Qdrant settings or credentials. An absent/blank LightRAG API key fails startup.

| Environment variable | Default | Purpose |
| --- | --- | --- |
| `LIGHTRAG_BASE_URL` | `http://127.0.0.1:9621` | LightRAG HTTP server |
| `LIGHTRAG_API_KEY` | Required | Server-side `X-API-Key` for LightRAG |
| `LIGHTRAG_CONNECT_TIMEOUT` | `10s` | Upstream connection timeout |
| `LIGHTRAG_READ_TIMEOUT` | `900s` | Timeout for each upstream request |
| `SERVER_ADDRESS` | `127.0.0.1` | Java server bind address |
| `SERVER_PORT` | `8080` | Java server port |

The Java API is available locally at `http://127.0.0.1:8080`. Its endpoints do
not require clients to supply the upstream key; the server supplies its configured
credential. Keep the default loopback binding for local use. Docker deployment
of the Java app requires a reachable LightRAG container URL instead of host
loopback, plus an explicit server bind address.

Build an executable JAR and run the integration tests with:

```bash
mvn verify
java -jar target/graphRag-1.0-SNAPSHOT.jar
```

### Java formatting

Spotless applies Google Java Format to production and test Java sources.
The plugin and formatter versions are pinned in `pom.xml`. Formatting is checked
during Maven's `validate` phase, so `mvn test`, `mvn package`, and `mvn verify`
fail early when a Java file needs formatting.

```bash
mvn spotless:apply  # Format Java sources
mvn spotless:check  # Check formatting without changing files
mvn verify          # Check formatting, run tests, and build the executable JAR
```

### Swagger and OpenAPI documentation

- [Swagger UI](http://127.0.0.1:8080/swagger-ui.html): expand an operation and
  select **Try it out** to upload files, submit text, poll progress, or retrieve knowledge.
- [OpenAPI JSON](http://127.0.0.1:8080/v3/api-docs)
- [OpenAPI YAML](http://127.0.0.1:8080/v3/api-docs.yaml)

Swagger's batch upload form accepts multiple files under `files`. Request
schemas, examples, ingestion acknowledgements, and error responses are included.
The API key stays in the Java process and is not embedded in Swagger.

### Java REST endpoints

| Method | Java endpoint | LightRAG endpoint | Result |
| --- | --- | --- | --- |
| POST | `/api/documents/upload` | `/documents/upload` once per file | Per-file acknowledgement or error |
| POST | `/api/documents/text` | `/documents/text` | One text ingestion tracking ID |
| POST | `/api/documents/texts` | `/documents/texts` | Tracking ID for a text batch |
| GET | `/api/documents/track-status/{trackId}` | `/documents/track_status/{trackId}` | Document statuses and error details |
| GET | `/api/documents/pipeline-status` | `/documents/pipeline_status` | Indexing pipeline status |
| POST | `/api/knowledge/retrieve` | `/query/data` | Entities, relationships, chunks, references, metadata |
| POST | `/api/knowledge/query` | `/query` | Generated answer and references |

### Use the Java endpoints

Upload several files in one request using repeated `files` parts:

```bash
curl --fail-with-body -sS http://127.0.0.1:8080/api/documents/upload \
  -F 'files=@/absolute/path/first.pdf' \
  -F 'files=@/absolute/path/second.txt'
```

The response contains `total`, `accepted`, `failed`, and `results` in input
order. Each accepted result contains `ingestion.track_id`; each failed result
contains `statusCode` and `error`. HTTP **202** means every file was accepted;
HTTP **207** means at least one failed, including when all fail. Inspect the
results even when curl exits successfully. Uploads run sequentially, without
automatic retries, so the batch duration can exceed a single-request timeout.
An upstream timeout does not prove rejection: inspect LightRAG before retrying.

Empty files and filenames containing directory paths are rejected before any
file in the batch is uploaded. The default multipart limits are 100 MB per
file and 500 MB per request; normal Spring Boot multipart properties can override
these limits. LightRAG applies its own file types, size limits, and source-name
conflict rules. Already accepted files keep processing if another upload fails.

Submit one text document, or an aligned batch of texts and optional source names:

```bash
curl --fail-with-body -sS http://127.0.0.1:8080/api/documents/text \
  -H 'Content-Type: application/json' \
  -d '{"text":"Atlas uses Neo4j for graphs and Qdrant for vectors.","file_source":"atlas-overview.txt"}'

curl --fail-with-body -sS http://127.0.0.1:8080/api/documents/texts \
  -H 'Content-Type: application/json' \
  -d '{"texts":["Atlas is owned by Platform Engineering.","Atlas uses LightRAG."],"file_sources":["atlas-owner.txt","atlas-engine.txt"]}'
```

Poll each returned tracking ID. HTTP 202 acknowledges ingestion; indexing still
continues inside LightRAG. Wait for the documents' statuses to become `processed`
before querying. An unknown tracking ID can return an empty document list.

```bash
curl --fail-with-body -sS \
  http://127.0.0.1:8080/api/documents/track-status/REPLACE_WITH_TRACK_ID

curl --fail-with-body -sS http://127.0.0.1:8080/api/documents/pipeline-status
```

Retrieve evidence without generating an answer, or request a cited answer:

```bash
curl --fail-with-body -sS http://127.0.0.1:8080/api/knowledge/retrieve \
  -H 'Content-Type: application/json' \
  -d '{"query":"How does Atlas store its knowledge?","mode":"mix","enable_rerank":true}'

curl --fail-with-body -sS http://127.0.0.1:8080/api/knowledge/query \
  -H 'Content-Type: application/json' \
  -d '{"query":"Who owns Atlas and which databases does it use?","mode":"mix","enable_rerank":true,"include_references":true,"include_chunk_content":true}'
```

Both operations preserve LightRAG's JSON response, including source references.
The retrieval endpoint can still invoke model-based keyword extraction, but
skips final answer generation. `bypass` is supported only by the query endpoint.
Optional `top_k`, `chunk_top_k`, and token-budget fields are forwarded when
supplied; otherwise LightRAG's settings apply. Unknown JSON fields and invalid
inputs return HTTP 400. The Java endpoints return complete JSON responses;
streaming remains available through LightRAG's own `/query/stream` endpoint.

LightRAG HTTP client errors such as 409, 413, 422, and 429 retain their status.
Upstream authentication errors and server/protocol errors map to 502, connection
failures to 503, and timeouts to 504. Error bodies contain `code`, `message`, and,
when available, `upstreamStatus` and the original JSON `details`. For batch
uploads these errors appear on the individual file result.

The tests use an isolated HTTP stub and exercise the complete Java request path,
including multipart forwarding, partial failures, credentials, progress,
retrieval metadata, validation, timeouts, and generated Swagger documentation.

## LightRAG deployment

This deployment uses the already running LiteLLM stack at
`/Users/rajatnigam/workspace/home_ai_stack/litellm-tev-stack/docker-compose.yml`.
It creates dedicated Neo4j and Qdrant instances for LightRAG. Existing services
and their volumes are separate.

The configuration was derived from [LightRAG's full Compose example](https://github.com/HKUDS/LightRAG/blob/main/docker-compose-full.yml)
and checked against the [v1.5.8 release](https://github.com/HKUDS/LightRAG/releases/tag/v1.5.8).
It uses published images and needs neither a LightRAG source checkout nor GPU
containers. Model inference stays in the existing LiteLLM/Ollama stack.

| Purpose | LiteLLM alias | Local model |
| --- | --- | --- |
| Entity extraction, keywords, answers | `ornith-reasoner` | `ornith-1.5:9b` |
| Embeddings | `memory-embed` | `nomic-embed-text:v1.5`, 768 dimensions |
| Reranking | `memory-rerank` | `qllama/bge-reranker-v2-m3:latest`, served by the existing llama.cpp sidecar |

Chat and embeddings use `http://litellm:4000/v1`. Reranking uses the **complete**
endpoint `http://litellm:4000/rerank` with LightRAG's `cohere` binding. These are
the aliases found in your LiteLLM `config.yaml`; sending Ollama names directly
to this proxy would require additional aliases. `LLM_MODEL=graphiti-extract`
is an available alternative backed by `SparkLLM/Spark-X2.6-4B:latest`.
The existing `qwen-coder` alias currently routes to
OpenAI, so it is not the default here.

## Start

Requirements: Docker Compose v2, the running LiteLLM stack, and free port 9621.
The new containers have memory ceilings of 4 GiB for LightRAG and 2 GiB each for
Neo4j and Qdrant, in addition to your existing stack and host Ollama usage.
Adjust the limits in `.env` to match your machine and document workload.

A local, gitignored `.env` is prepared with the existing LiteLLM master key and
independent random credentials for this stack. It also holds every service's
environment settings: server paths, models, embedding/reranking options,
storage connections, and database settings. `.env.example` lists the same
settings with blank credential placeholders. Keep `.env` private. For a fresh
checkout without that file:

```bash
cp .env.example .env
chmod 600 .env
# Edit .env: copy LITELLM_MASTER_KEY from the existing LiteLLM .env.
# Fill each of the five other blank values independently using:
openssl rand -hex 32
```

The values in the prepared `.env` and the suggested hexadecimal replacements
can be loaded into a shell for the examples below:

```bash
set -a
. ./.env
set +a
export LIGHTRAG_URL="http://127.0.0.1:${LIGHTRAG_PORT:-9621}"

docker network inspect "$LITELLM_NETWORK" >/dev/null
docker compose config --quiet
docker compose pull
docker compose up -d --wait --wait-timeout 300
docker compose ps

curl --fail-with-body -sS "$LIGHTRAG_URL/health" \
  -H "X-API-Key: $LIGHTRAG_API_KEY"
```

Compose reads `.env` automatically and supplies each service only its explicitly
referenced environment settings. Shared values such as `LITELLM_MASTER_KEY`,
`LITELLM_API_BASE`, and `NEO4J_PASSWORD` feed the derived settings in `.env`,
so credentials do not need to be copied into multiple assignments. Exported
shell variables take precedence; reload `.env` into your shell after editing it
if you previously sourced it.

`LIGHTRAG_PORT` selects the published host port; `LIGHTRAG_CONTAINER_PORT`
selects the application port inside the container. The port mapping and health
check follow these values. LightRAG and Qdrant volume targets also follow their
configured storage paths. Keep the quoted trailing spaces in
`EMBEDDING_DOCUMENT_PREFIX` and `EMBEDDING_QUERY_PREFIX`.

After changing `.env`, run `docker compose config --quiet` to validate it and
`docker compose up -d --wait --wait-timeout 300` to apply it. A plain restart
does not reload changed environment values. The `--quiet` validation avoids
printing the resolved configuration, which contains credentials.

Use the [UI walkthrough](#observe-lightrag-in-the-ui) below to log in and inspect
documents, the knowledge graph, and answers. Programmatic requests use
`X-API-Key`. The API schema is at `http://127.0.0.1:9621/docs`.

Only LightRAG publishes a host port, bound to loopback. Neo4j and Qdrant are
on a private Docker network and require credentials. LightRAG also joins
`litellm-tev-stack_default`, the network verified on your running LiteLLM
container. This avoids relying on `host.docker.internal` reaching a host port
bound only to `127.0.0.1`. Set `LITELLM_NETWORK` if that stack's project name
changes. Unique database aliases (`graphrag-neo4j`, `graphrag-qdrant`) prevent
LightRAG from resolving the existing stack's `neo4j` service by mistake.
Start that stack first; Compose cannot manage readiness of external
services. For remote access, put an authenticated TLS reverse proxy in front
of LightRAG and retain API authentication.

### TLS verification between LightRAG and LiteLLM

The private `.env` and `.env.example` contain:

```dotenv
LIGHTRAG_LITELLM_SSL_VERIFY="false"
```

This is a **custom setting implemented by this repository's startup adapter**
at `docker/lightrag/start_lightrag.py`. The pinned LightRAG v1.5.8 image has no
native environment switch for outgoing model certificate verification; its
[OpenAI client factory](https://github.com/HKUDS/LightRAG/blob/v1.5.8/lightrag/llm/openai.py)
and [rerank client](https://github.com/HKUDS/LightRAG/blob/v1.5.8/lightrag/rerank.py)
use different HTTP libraries. The adapter is mounted read-only and runs before
the normal LightRAG server, preserving the image's existing privilege drop.

With `false`, the adapter uses [HTTPX's `verify=False`](https://www.python-httpx.org/advanced/ssl/)
for chat/embedding clients and [aiohttp's `ssl=False`](https://docs.aiohttp.org/en/stable/client_advanced.html#ssl-control-for-tcp-sockets)
for reranking. It applies to the HTTPS origins configured in `LLM_BINDING_HOST`,
`EMBEDDING_BINDING_HOST`, and `RERANK_BINDING_HOST`. Certificate and hostname
verification are disabled for those origins. Other origins retain verification,
and affected requests do not follow redirects. Set the value to `true` to restore
normal TLS verification. The missing-variable default in the adapter is `true`.

The current `http://litellm:4000` URLs use HTTP, so certificate verification does
not apply. If you switch to an HTTPS LiteLLM endpoint, update `LITELLM_API_BASE`
and `LITELLM_RERANK_URL`, or the individual binding hosts, in `.env`.
This setting controls LightRAG's outgoing model connections; the Java client
and the LightRAG server's incoming HTTPS configuration are separate.

Apply changes by recreating the LightRAG service after its databases are running:

```bash
docker compose config --quiet
docker compose up -d --no-deps --force-recreate --wait --wait-timeout 300 lightrag
```

The adapter is tested against the pinned v1.5.8 image. Recheck it when upgrading
LightRAG or its HTTP libraries. Its self-signed TLS tests run entirely inside a
temporary container without data volumes or external networking:

```bash
docker run --rm --network none --env OPENSSL_armcap=0 \
  --mount "type=bind,source=$PWD/docker/lightrag,target=/app/lightrag_runtime,readonly" \
  --entrypoint python ghcr.io/hkuds/lightrag:v1.5.8 \
  /app/lightrag_runtime/test_tls.py
```

## Observe LightRAG in the UI

1. From this project directory, start the services and check their health:

   ```bash
   cd /Users/rajatnigam/workspace/java_classes/graphRag
   docker compose up -d --wait --wait-timeout 300
   docker compose ps
   ```

   Wait for `lightrag`, `neo4j`, and `qdrant` to report healthy. The existing
   LiteLLM stack must already be running.

2. In a browser on this machine, open
   [LightRAG WebUI](http://127.0.0.1:9621/webui). If you changed `LIGHTRAG_PORT`
   in `.env`, use that port in the URL.

3. Log in with username **`admin`** and the value of
   **`LIGHTRAG_ADMIN_PASSWORD`** in this project's `.env`. Read it in your local
   editor. The browser login uses the account password; `LIGHTRAG_API_KEY` is
   the separate credential used by the curl examples.

4. Open **Documents** to inspect uploads and indexing status. Click **Upload**
   to select a `.txt` file or a text PDF, or use the indexing curls below;
   documents inserted through the API appear here too. Click **Pipeline** to
   inspect processing progress and messages. Wait for the document to show
   **Completed** before querying; the corresponding API status is `processed`.
   Local model extraction can take several minutes. Inspect any **Failed**
   document and its error before using **Scan/Retry** to retry processing.

5. Open **Knowledge Graph** after indexing completes. Refresh the graph to
   load the latest entities and relationships. Use **Search node name** to find
   an extracted entity, then select nodes and edges to inspect their details.
   For the sample document below, look for entities such as `Atlas`, `Neo4j`,
   or `Qdrant`; exact names and relationships depend on model extraction.

6. Open **Retrieval** and its **Parameters** panel. Set **Query Mode** to
   **Mix**, enable reranking, and start with **KG Top K = 20** and
   **Chunk Top K = 10**. To match the server's context budget, set
   **Max Entity Tokens = 2000**, **Max Relation Tokens = 2000**, and
   **Max Total Tokens = 12000**. Keep **Only Need Context** and
   **Only Need Prompt** disabled to generate an answer. After indexing the
   sample document, ask:

   > Who owns Atlas, and which databases does it use for graph and vector storage?

   Inspect the answer and its source references. Requests use `ornith-reasoner`
   through LiteLLM. UI query parameters are saved in this browser, so check
   them explicitly when comparing results with curl requests.

For a simpler query interface, open
[LightRAG Workspace](http://127.0.0.1:9621/workspace) in the same browser. It
uses the same login and inherits that browser's saved query parameters. Use
`/webui` for document management and graph inspection.

If the page does not load, verify the services and application health:

```bash
docker compose ps
docker compose logs --tail=100 lightrag
curl --fail-with-body -sS http://127.0.0.1:9621/health
```

Use your configured port if it differs from 9621. A login failure usually
requires checking the account password in `.env`; after editing credentials,
run `docker compose up -d lightrag` to recreate the container with the new
environment. If the graph is empty, first confirm the document is **Completed**,
then refresh the graph. A healthy server can still have no indexed documents.

## Check LiteLLM independently

These requests run on the host, where the existing loopback port is reachable.
They help distinguish model configuration problems from ingestion problems.

```bash
curl --fail-with-body -sS http://127.0.0.1:4000/v1/models \
  -H "Authorization: Bearer $LITELLM_MASTER_KEY"

curl --fail-with-body -sS http://127.0.0.1:4000/v1/embeddings \
  -H "Authorization: Bearer $LITELLM_MASTER_KEY" \
  -H 'Content-Type: application/json' \
  -d '{"model":"memory-embed","input":["search_document: LightRAG stores graph data in Neo4j."],"encoding_format":"float"}'

curl --fail-with-body -sS http://127.0.0.1:4000/rerank \
  -H "Authorization: Bearer $LITELLM_MASTER_KEY" \
  -H 'Content-Type: application/json' \
  -d '{"model":"memory-rerank","query":"Where is graph data stored?","documents":["Graph data is stored in Neo4j.","It is raining today."],"top_n":2}'
```

## Index a document

Create a small document and upload it. This example uses `jq` to capture the
tracking ID; it is also present in the raw JSON response if you prefer to copy it.

```bash
mkdir -p samples
cat > samples/platform.txt <<'EOF'
Atlas is an internal document search platform owned by the Platform Engineering team.
Atlas uses LightRAG to extract entities and relationships from documents.
Neo4j stores Atlas's knowledge graph. Qdrant stores its vectors.
LiteLLM routes embeddings to nomic-embed-text:v1.5 and reranking to bge-reranker-v2-m3.
Atlas keeps uploaded source documents and indexing state in persistent Docker volumes.
EOF

UPLOAD_RESPONSE=$(curl --fail-with-body -sS -X POST \
  "$LIGHTRAG_URL/documents/upload" \
  -H "X-API-Key: $LIGHTRAG_API_KEY" \
  -F 'file=@samples/platform.txt')
printf '%s\n' "$UPLOAD_RESPONSE" | jq .
TRACK_ID=$(printf '%s' "$UPLOAD_RESPONSE" | jq -er '.track_id | select(length > 0)')
```

Replace the file with `-F 'file=@/absolute/path/document.pdf'` for a PDF.
Use text PDFs; scanned pages require OCR/extraction capabilities beyond this
basic configuration. Uploads are persisted in the inputs volume.

An upload response acknowledges enqueueing. Wait for the document status to
become `processed` before querying. Poll this endpoint; local extraction can
take several minutes:

```bash
curl --fail-with-body -sS \
  "$LIGHTRAG_URL/documents/track_status/$TRACK_ID" \
  -H "X-API-Key: $LIGHTRAG_API_KEY" | jq .

curl --fail-with-body -sS "$LIGHTRAG_URL/documents/pipeline_status" \
  -H "X-API-Key: $LIGHTRAG_API_KEY" | jq .
```

The tracking response includes `documents`, `status_summary`, and `total_count`.
If a document is `failed`, inspect its `error_msg` and the server logs. Uploading
a different file under an existing source name can return HTTP 409; use a new
name or deliberately manage the existing document through the API/WebUI.

You can also index text without uploading a file. Use a distinct source name:

```bash
curl --fail-with-body -sS -X POST "$LIGHTRAG_URL/documents/text" \
  -H "X-API-Key: $LIGHTRAG_API_KEY" \
  -H 'Content-Type: application/json' \
  -d '{"text":"Atlas is owned by Platform Engineering. Atlas uses Neo4j for its knowledge graph and Qdrant for vectors.","file_source":"atlas-overview.txt"}'
```

This also returns a `track_id`; check it in the same way. API-inserted text is
stored in the KV volume, even though it is not an uploaded input file.

## Query the indexed documents

`mix` combines graph and vector retrieval. Reranking is configured globally and
enabled explicitly in these requests. References identify source documents.

```bash
curl --fail-with-body -sS -X POST "$LIGHTRAG_URL/query" \
  -H "X-API-Key: $LIGHTRAG_API_KEY" \
  -H 'Content-Type: application/json' \
  -d '{
    "query":"Who owns Atlas, and which databases does it use for graph and vector storage?",
    "mode":"mix",
    "enable_rerank":true,
    "include_references":true,
    "include_chunk_content":true,
    "top_k":20,
    "chunk_top_k":10
  }'
```

Inspect retrieved entities, relationships, chunks, and references through the
data endpoint when debugging retrieval:

```bash
curl --fail-with-body -sS -X POST "$LIGHTRAG_URL/query/data" \
  -H "X-API-Key: $LIGHTRAG_API_KEY" \
  -H 'Content-Type: application/json' \
  -d '{"query":"How does Atlas store its knowledge?","mode":"mix","enable_rerank":true}'
```

Stream an answer as newline-delimited JSON:

```bash
curl --fail-with-body -N -sS -X POST "$LIGHTRAG_URL/query/stream" \
  -H "X-API-Key: $LIGHTRAG_API_KEY" \
  -H 'Content-Type: application/json' \
  -d '{"query":"Explain the Atlas architecture.","mode":"mix","enable_rerank":true,"include_references":true,"stream":true}'
```

## Persistence and operations

All volumes are named and scoped to the Compose project `graphrag-lightrag`.
Docker manages ownership and provides a Linux filesystem for the databases,
including when running on Docker Desktop. Missing host files cannot accidentally
become directory mounts: this deployment does not mount `.env` or `config.ini`.
Configuration and credentials are read from `.env` through explicit per-service
environment references in Compose.
The LightRAG image entrypoint fixes writable volume ownership and runs the
application as UID/GID 1000.

| Volume | Container path | Contents |
| --- | --- | --- |
| `lightrag_storage` | `/app/data/rag_storage` | JSON KV, document status, workspace configuration, extraction/answer cache |
| `lightrag_inputs` | `/app/data/inputs` | Uploaded documents and parsing artifacts |
| `lightrag_prompts` | `/app/data/prompts` | Custom prompts, if added |
| `lightrag_logs` | `/app/data/logs` | Rotated application logs |
| `lightrag_cache` | `/app/data/cache` | Runtime library/download caches, under the entrypoint's ownership-managed data directory |
| `neo4j_data` | `/data` | Graph database, transactions, and authentication state |
| `neo4j_logs` | `/logs` | Database logs |
| `neo4j_plugins` | `/plugins` | Matching APOC Core plugin for graph exploration |
| `neo4j_import` | `/var/lib/neo4j/import` | Optional database imports |
| `qdrant_storage` | `/qdrant/storage` | Vector collections and WAL |
| `qdrant_snapshots` | `/qdrant/snapshots` | Snapshots created through Qdrant's API |

Docker's actual volume names include the `graphrag-lightrag_` prefix.
Neo4j and Qdrant do not replace the JSON stores: back up `lightrag_storage`
alongside both databases and source inputs. This is a persistent single-host
deployment, with one LightRAG instance; the JSON stores are not intended for
independent replicas. Moving to multiple instances needs shared KV/status storage
and a separate deployment design.

For a consistent, simple maintenance backup, stop writers and both databases
before taking filesystem backups of the named volumes, then restart them:

```bash
docker compose stop
# Back up every volume listed above using your Docker-volume backup tooling.
# Store copies off-host and test a full restore into a separate project.
docker compose start
```

Named volumes survive container replacement and `docker compose down`.
**`docker compose down -v` deletes them.** Snapshots are not scheduled
automatically. Changing `.env`'s `NEO4J_PASSWORD` after initial database creation
does not rotate the password stored in Neo4j; rotate it in the database first.

```bash
docker compose logs --tail=100 -f lightrag
docker compose logs --tail=100 neo4j qdrant
docker compose restart lightrag
docker compose down
```

### LightRAG restarts with exit code 132 on ARM64

On this Docker host, the v1.5.8 ARM64 image crashed with an illegal instruction
while importing `cryptography` during authentication startup. The Compose file
maps `.env`'s `LIGHTRAG_OPENSSL_ARMCAP=0` to `OPENSSL_armcap` for LightRAG;
the same image passed its server import
with this setting. It disables OpenSSL's optional ARM CPU acceleration paths
through the [OpenSSL capability override](https://docs.openssl.org/master/man3/OPENSSL_armcap/).

After updating the Compose file, recreate the container to apply its environment:

```bash
docker compose up -d --no-deps --force-recreate --wait --wait-timeout 300 lightrag
docker compose ps
curl --fail-with-body -sS http://127.0.0.1:9621/health
```

Use your configured port if it differs from 9621. Recreating this service keeps
its named volumes. A plain `docker compose restart` does not apply changed
environment variables.

The health checks verify Neo4j with an authenticated Cypher query, Qdrant's
HTTP readiness response, and LightRAG's HTTP health endpoint. They do not prove
that a model can answer or that a particular upload finished processing.

Nomic embeddings use `search_document: ` and `search_query: ` prefixes; dimension
sending and base64 responses are disabled for the Ollama route. Treat the model,
dimension, and prefix settings as part of the index format. If you change them,
use a new workspace and reindex the original documents instead of mixing vector
representations. Reranker inputs are chunked to 1024 tokens to leave room for
queries within the existing sidecar's 4096-token context. This backend returns
raw relevance scores, so its scores should not be interpreted as probabilities.

Local 9B extraction quality depends on the document. Small chunks, low
concurrency, and long timeouts are configured as a starting point. Evaluate
entity extraction and cited answers with your own documents before relying on
the results.

Configuration references: [release environment variables](https://github.com/HKUDS/LightRAG/blob/v1.5.8/env.example),
[document routes](https://github.com/HKUDS/LightRAG/blob/v1.5.8/lightrag/api/routers/document_routes.py),
[query routes](https://github.com/HKUDS/LightRAG/blob/v1.5.8/lightrag/api/routers/query_routes.py),
and [rerank bindings](https://github.com/HKUDS/LightRAG/blob/v1.5.8/lightrag/rerank.py).
