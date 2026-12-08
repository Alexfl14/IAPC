# Backend (`rag-backend`)

Spring Boot 4.0.8 + Spring AI 2.0.1 service. It ingests PDFs and internet sources into Qdrant, searches them with
optional validated metadata filters and a reranker, and answers claims with a local Ollama model.

For setup, configuration and the demo script see the [root README](../README.md).

## Runtime

- Port `8081` (inside the Docker network only; from your machine use nginx: `http://localhost:8088/api`).
- Registers with Eureka as `rag-backend`.
- Talks to Qdrant (gRPC `6334`, REST `6333`) and to Ollama on the host (`host.docker.internal:11434`).
- Build and run with the stack: `docker compose up -d --build backend`.

## API

| Method | Path | Purpose |
|---|---|---|
| GET | `/api/health` | liveness |
| POST | `/api/ingestion/sync` | ingest new or changed PDFs from the folder |
| POST | `/api/ingestion/internet` | ingest the sources configured in `application.yaml` |
| POST | `/api/ingestion/sources` | ingest a list of sources, body `{"sources": [{"type": "web|pdf|repo", "url": "...", "path": "docs"}]}` |
| POST | `/api/ingestion/url` | ingest one source, body `{"type": "...", "url": "...", "path": "..."}` |
| GET | `/api/ingestion/documents` | indexed documents (version, chunks, source) |
| GET | `/api/ingestion/sample?n=20&docId=` | random chunks for the manual text-quality check |
| GET | `/api/search?query=&filter=&logic=&topK=&rerank=` | search with validated filters (400 lists the valid fields) |
| POST | `/api/verify` | claim verdict, body `{"claim": "..."}`, same `filter` / `logic` / `rerank` parameters |
| POST | `/api/chat` | question answered from the indexed documents, body `{"query": "..."}` |
| POST | `/api/eval/rerank?k=5` | MRR@k, recall@k and added latency with and without reranking |

Filter syntax and fields: [../STORIES-2-4.md](../STORIES-2-4.md). Requests to try: [../postman](../postman/iapc-rag.postman_collection.json).

## Code map (`src/main/java/com/example/demo`)

| Package / class | Role |
|---|---|
| `controller/FakeNewsVerificationController` | all endpoints above; `ApiExceptionHandler` maps errors to 400 / 500 |
| `service/FakeNewsVerificationService` | verdict and chat prompts (scoped to the indexed scientific papers) |
| `rag/config/service/RagIngestionService` | PDF reading, cleaning, chunking, metadata, checksum skip, replace on change |
| `rag/config/service/InternetIngestionService` + `HttpFetcher`, `HtmlExtractor`, `MarkdownCleaner` | web / remote PDF / repo docs, boilerplate removal, `source_url` and `fetch_date` |
| `rag/config/service/SearchFilter` | whitelist and validation of filters; builds the vector store expression |
| `rag/config/service/RetrievalService` | vector search (top-20) and optional rerank (top-5) |
| `rag/config/service/RerankerService` + `OllamaRerankScorer` | Qwen3-Reranker scoring through Ollama, fallback to vector order |
| `rag/config/service/EvaluationService` | golden-set evaluation (`src/main/resources/eval/golden-set.json`) |
| `rag/config/service/QdrantAdminClient`, `IndexInspectionService` | existing-chunk lookup, document list, sampling |
| `rag/config/service/PdfWatcherService` | watches the PDF folder |

The remaining controllers (`AiController`, `OllamaChatController`, `InternalQAController`, `DocumentChatController`) are old
lab leftovers and not part of the stories.

## Configuration

`src/main/resources/application.yaml`; the main values come from `.env` through `docker-compose.yml`
(`OLLAMA_CHAT_MODEL`, `OLLAMA_EMBED_MODEL`, `RERANKER_MODEL`, `QDRANT_COLLECTION`, `CHUNK_SIZE`, `CHUNK_OVERLAP`, `RERANK_ENABLED`).
Under `app.rag`: `chunk.*`, `pdf.*`, `rerank.*` (top-n, passage length, model), `internet.*` (sources, timeout, repo file limit).

## Tests

```powershell
cd backend
.\mvnw.cmd test            # needs JDK 25
```

Qdrant, the network and the models are replaced by stand-ins; the test table is in [../STORIES-2-4.md](../STORIES-2-4.md#tests).
The record of the manual checks is in [VERIFICATION.md](VERIFICATION.md).
