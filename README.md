# IAPC: RAG fact-checker against fake / outdated news

Terminal-only RAG application. You give it a claim, it retrieves evidence from indexed PDFs and internet sources in **Qdrant**
and a **local Ollama** model returns a verdict (TRUE, FALSE / MISINFORMATION, OUTDATED / SUPERSEDED,
UNVERIFIABLE FROM DOCUMENTS) with confidence, reasoning and cited sources. No external paid API is used.

Scope: Story 1 Task 1 (PDF ingestion), Story 2 Task 1 (internet ingestion), Story 3 Task 1 (safe metadata filtering),
Story 4 Task 1 (reranker).

## Architecture

```
 terminal client (frontend)
          |
        nginx :8088 ----> /api/*     -> backend :8081 (Spring Boot + Spring AI) --> Qdrant :6334 gRPC / :6333 REST
          |                                        |                               \--> Ollama on the Windows host :11434
          +-------------> /eureka/*  -> eureka-server :8761  <--- backend registers itself
```

All containers share one network (`iapc-net`) defined in `docker-compose.yml`.

## Documentation

| Document | Covers |
|---|---|
| [Root README](README.md) | Architecture, setup, configuration, demo workflow |
| [Story 1](STORY-1.md) | Task 1: PDF ingestion, metadata schema, manual chunk check |
| [Stories 2-4](STORIES-2-4.md) | Task 1 of each: internet ingestion, safe filters, reranker, tests |
| [Verification record](backend/VERIFICATION.md) | Acceptance checks and measurements to fill in |
| [Backend](backend/README.md) | API endpoints, code map, configuration |
| [Frontend client](frontend/README.md) | Terminal client commands and usage |
| [Eureka server](eureka-server/README.md) | Service-discovery configuration and endpoints |
| [Nginx gateway](nginx/README.md) | Public routes and proxy configuration |
| [Qdrant](qdrant/README.md) | Ports, collection, stored metadata, reset |
| [Postman collection](postman/iapc-rag.postman_collection.json) | Filter demo (AND / OR / invalid) |

| Service | Role |
|---|---|
| `qdrant` | vector database, collection `fake_news_rag` (volume `qdrant_data`; dashboard `http://localhost:6333/dashboard`, gRPC `6334` inside the network) |
| `eureka-server` | service discovery |
| `backend` | PDF + internet ingestion, filtered search, reranker, claim verification, Q&A |
| `nginx` | single entry point on the network (`/api`, `/eureka`) |
| `frontend` | terminal client, started on demand (compose profile `cli`) |

Ollama is **not** a container: it runs on the Windows host (`host.docker.internal:11434`).

## Run

Prerequisites: Docker Desktop, Ollama (`ollama pull llama3.2:3b`, `ollama pull nomic-embed-text` and `ollama pull dengcao/Qwen3-Reranker-0.6B:F16`; `start-all.cmd` pulls missing models).

```powershell
.\start-all.cmd          # builds images, starts the stack, waits for health, opens the terminal client
.\stop-all.cmd           # stops the containers (data is kept)
```

Manual: `docker compose up -d --build`, then `docker compose --profile cli build frontend`
and `docker compose run --rm frontend`. The first start embeds all PDFs on CPU and can take several minutes.

## Configuration (no secrets in the repo)

Everything is a non-sensitive setting, set in `.env` (committed, "no secrets" header) or as an environment variable.
Real secrets, if ever needed, go in `.env.local` (git-ignored). Nothing in the stack needs a secret today.

| Variable | Default | Meaning |
|---|---|---|
| `OLLAMA_CHAT_MODEL` | `llama3.2:3b` | chat model (pinned tag) |
| `RERANKER_MODEL` | `dengcao/Qwen3-Reranker-0.6B:F16` | Story 4 reranker, served by Ollama (pinned tag) |
| `OLLAMA_EMBED_MODEL` | `nomic-embed-text` | embedding model |
| `QDRANT_COLLECTION` | `fake_news_rag` | Qdrant collection |
| `CHUNK_SIZE` | `600` | chunk size in **tokens** |
| `CHUNK_OVERLAP` | `100` | overlap between consecutive chunks of a page, in **characters** (0 = off) |
| `RERANK_ENABLED` | `true` | rerank retrieved candidates (top-20 -> top-5) |

More settings in `backend/src/main/resources/application.yaml`: `app.rag.rerank.*` (top-n, passage length),
`app.rag.internet.*` (sources, timeout, user agent, repo file limit), `app.rag.chunk.*`, `app.rag.pdf.*`.

## Stories

| Story | What | Details |
|---|---|---|
| 1, Task 1 | PDFs read, cleaned, chunked, embedded; metadata `doc_id, version, source, page, chunk_index, checksum`; re-run = no duplicates; changed file replaces old chunks | [STORY-1.md](STORY-1.md) |
| 2, Task 1 | web page, remote PDF, repo docs; boilerplate removed; `source_url` + `fetch_date`; a failed source does not stop the batch | [STORIES-2-4.md](STORIES-2-4.md) |
| 3, Task 1 | `filter=field:operator:value` + `logic=and|or`, whitelist, 400 with valid fields, null filter = normal flow | [STORIES-2-4.md](STORIES-2-4.md) |
| 4, Task 1 | retrieve top-20, Qwen3-Reranker to top-5, MRR / recall@k on a golden set, fallback to vector order | [STORIES-2-4.md](STORIES-2-4.md) |

Terminal client (menu or one-shot, e.g. `docker compose run --rm frontend internet`): see [frontend/README.md](frontend/README.md).

## Tests

JUnit 5 + Mockito; Qdrant, network and language model are replaced by stand-ins, PDFs are generated on the fly.
Test table: [STORIES-2-4.md](STORIES-2-4.md#tests).

```powershell
cd backend
.\mvnw.cmd test            # needs JDK 25
```

Without a local JDK: `docker run --rm -v "${PWD}:/w" -v "$HOME/.m2:/root/.m2" -w /w eclipse-temurin:25-jdk-noble bash -c "sed -i 's/\r$//' mvnw && sh mvnw test"`

## Logging

SLF4J, INFO by default. Logged: ingestion start/skip/finish per document, replaced versions, failed sources and PDFs
(ERROR with cause), reranker failures (WARN, fallback to vector order), Qdrant/LLM errors (API answers `500 {"error": ...}`);
invalid filters answer `400` with the valid fields.

## Demo script

Start the client with `docker compose run --rm frontend` and use the menu:

1. Menu 4 (list documents) -> 15 PDF documents, version 1.
2. Menu 5 (sample) -> 20 random chunks; fill the table in [backend/VERIFICATION.md](backend/VERIFICATION.md).
3. Menu 1 (PDF folder) again -> 0 ingested (no duplicates).
4. Menu 2 (internet sources): enter a web page, a PDF and a repo one by one, plus a broken URL -> the broken one shows FAILED and the rest continue.
5. Postman collection: single, AND, OR and invalid filters (400 with the valid fields).
6. Menu 6 (verify a claim): a true, a false and an off-topic claim.
7. Menu 7 (evaluate the reranker) -> MRR@5 / recall@5 with and without rerank and added latency; record them in VERIFICATION.md.

## Known limits

- The code was written without Maven Central or Ollama access: run `.\mvnw.cmd test` and the demo after every change. The Qwen3 reranker output format in particular depends on your Ollama version.
- The golden set is a draft; add harder questions before judging the reranker.
- Which sample PDFs contain tables or several columns was not verified; use `sample --doc <id>`.
- PDFBox may log "Comparison method violates its general contract": harmless.
- Data indexed by the earlier manifest-based version has no `checksum`: `docker compose down -v` once and ingest again.
- The old lab copy under `IAPC/` is git-ignored and no longer tracked; its lab DB password is still in git history.

## Secrets note

The old nested copy (`IAPC/demo/additional/`) contained a lab database password. It is untracked now but stays in git history: rotate the password if it is used anywhere.
