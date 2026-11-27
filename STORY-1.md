# Story 1, Task 1: PDF ingestion

Goal: the PDFs in `local_rag_pdfs/` are ingested end to end into Qdrant with a full, traceable metadata schema.
(Tasks 2-4 of this story, update with atomic replacement, delete, and manifest / re-index, are not part of the project any more.)

For architecture, setup and the full configuration table see [README.md](README.md).
Internet ingestion, filters and the reranker are in [STORIES-2-4.md](STORIES-2-4.md).

## Acceptance criteria and how they are met

| Criterion | How |
|---|---|
| A sample set of PDFs (one with tables, one multi-column) is ingested end to end | the 15 PDFs in `local_rag_pdfs/` are ingested at startup, by the folder watcher, and by menu 1 / `pdfs`. **You have to confirm which of them has tables and which is multi-column** (see the manual check). |
| Every chunk carries the full metadata schema | `doc_id`, `version`, `source`, `page`, `chunk_index`, `checksum` (below) |
| Chunk size, overlap and embedding model are configurable and documented | table below |
| Re-running the same file creates no duplicates | the file's SHA-256 is compared with what is stored for its `doc_id`; unchanged = skipped. Chunk ids are also deterministic (`doc_id` + `checksum` + `chunk_index`). |
| Manual check of 20 random chunks shows no garbled text | menu 5 / `sample` prints 20 random chunks in full; record the result in [backend/VERIFICATION.md](backend/VERIFICATION.md) |

## Chunk metadata schema

| Field | Meaning |
|---|---|
| `doc_id` | file name without `.pdf` |
| `version` | 1 for a new document; if the same `doc_id` comes back with different content, the old chunks are replaced and the version goes up by one |
| `source` | file name |
| `page` | PDF page number |
| `chunk_index` | position of the chunk within the document |
| `checksum` | SHA-256 of the PDF file |

## Configuration

| Setting | Where | Default |
|---|---|---|
| Chunk size (tokens) | `CHUNK_SIZE` in `.env` | 600 |
| Chunk overlap (characters, 0 = off) | `CHUNK_OVERLAP` in `.env` | 100 |
| Embedding model | `OLLAMA_EMBED_MODEL` in `.env` | `nomic-embed-text` |
| Qdrant collection | `QDRANT_COLLECTION` in `.env` | `fake_news_rag` |
| Minimum chunk size / minimum size to embed / max chunks / keep separator | `app.rag.chunk.*` in `application.yaml` | 200 chars / 50 chars / 8192 / true |
| PDF folder, read mode, pages per unit, header and footer lines to drop, folder watcher | `app.rag.pdf.*` | `/app/pdfs/*.pdf`, page, 1, 0 / 0, on |
| Qdrant REST URL (used to look up existing chunks and to sample) | `app.rag.qdrant-rest-url` | `http://qdrant:6333` |

Changing the embedding model: the vector size is fixed per collection, so also change `QDRANT_COLLECTION`:

```powershell
ollama pull all-minilm
$env:OLLAMA_EMBED_MODEL='all-minilm'; $env:QDRANT_COLLECTION='fake_news_rag_minilm'; docker compose up -d backend
```

## How ingestion works

1. Read the PDF page by page.
2. **Clean** the text: ligatures, soft hyphens, words hyphenated across lines, decimals split by a space (`38. 6` becomes `38.6`).
3. Split by tokens, then add the configured overlap manually (Spring AI's splitter has none).
4. Embed with the configured Ollama model and store with the metadata above.
5. A PDF that fails is logged and skipped; the other PDFs carry on.

Same `doc_id` and same checksum: skipped. Same `doc_id`, different checksum: the new chunks are written as version + 1 and
the old ones are removed (a simple replace, not atomic).

## Manual check of 20 random chunks

Menu 5 / `sample` prints 20 random chunks. Read them, mark readable or garbled, and note which file has tables and which has
several columns (`sample --doc <doc_id>` shows chunks of one file). The record is in [backend/VERIFICATION.md](backend/VERIFICATION.md).
There is no automatic garble detection: it is a human check by design.

## Tests (Story 1)

`RagIngestionServiceTest` (success: full metadata schema, re-run creates no duplicates, changed file replaces old chunks;
failure: a failed write is logged, partial chunks are cleaned up and the other PDF still ingests) and `TextCleanerTest`.
The whole suite is listed in [STORIES-2-4.md](STORIES-2-4.md#tests). Run it with `cd backend; .\mvnw.cmd test` (JDK 25).

## Known limits

- PDFBox may log "Comparison method violates its general contract" on some pages: harmless, text order on that page can differ.
- Text cleaning cannot repair every extraction problem.
- Chunks indexed by an earlier version of this project (with a manifest) have no `checksum` field: run `docker compose down -v`
  once and ingest again, or they are treated as old chunks of that `doc_id` and replaced on the next change.
