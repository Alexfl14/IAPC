# Qdrant (vector database)

Qdrant has no code in this project: it runs from the `qdrant/qdrant:latest` image (service `qdrant` in `docker-compose.yml`).
This page only documents how the project uses it. For setup see the [root README](../README.md).

## Ports and data

| What | Where |
|---|---|
| REST API and dashboard | published on `http://localhost:6333` (`/dashboard`) |
| gRPC (used by Spring AI) | `qdrant:6334`, inside the Docker network only |
| Data | Docker volume `qdrant_data` (kept when you stop the stack) |
| Healthcheck | TCP check on port 6333; the backend and nginx wait for it |

## Collection

- Name: `fake_news_rag` (`QDRANT_COLLECTION` in `.env`). Spring AI creates it on first start (`initialize-schema: true`).
- Vector size is fixed when the collection is created (768 for `nomic-embed-text`). If you change `OLLAMA_EMBED_MODEL`,
  also change `QDRANT_COLLECTION` (see [../STORY-1.md](../STORY-1.md)).
- Each point holds the chunk text (`doc_content`) and the metadata `doc_id`, `version`, `source`, `page`, `chunk_index`,
  `checksum`, plus `source_url` and `fetch_date` for internet sources. Point ids are UUIDs derived from
  `doc_id`, `checksum` and `chunk_index`.
- The backend also reads Qdrant over REST (`APP_RAG_QDRANT_REST_URL`) to look up the chunks of a document before ingesting it.

## Look at the data

- Dashboard: `http://localhost:6333/dashboard`, open the collection and browse points and their payload.
- Collection info: `curl http://localhost:6333/collections/fake_news_rag`

## Reset

`docker compose down -v` removes the volume, so the collection is empty at the next start and the PDFs are ingested again.

## Known limit

The image tag is `latest`, so it is not pinned. For a reproducible setup, replace it in `docker-compose.yml` with a fixed version.
