# Verification record (Story 1-4, Task 1)

Fill this in while demonstrating to the product owner (commands: demo script in the root README).
Nothing here has been filled in automatically.

Date: ____  Presenter: ____  Embedding model: ____  Chunk size / overlap: ____ / ____  Chat model / reranker model (digests from `ollama list`): ____ / ____

## Automated tests

| Check | Result |
|---|---|
| `cd backend; .\mvnw.cmd test` | tests run: ___, failures: ___ |

## Acceptance checks

| # | Story | Check | Command | Expected | Result |
|---|---|---|---|---|---|
| 1 | S1 | 15 PDFs indexed, metadata complete | `docs` | 15 rows, version 1, chunk counts | |
| 2 | S1 | Re-run creates no duplicates | `pdfs` | 0 ingested | |
| 3 | S1 | Changed file replaces old chunks | change a PDF, `pdfs`, `docs` | version 2, chunk count of the new file | |
| 4 | S2 | Web page, remote PDF, repo docs ingested | `internet` | 3 INGESTED | |
| 5 | S2 | Failed source does not stop batch | `internet` | broken URL FAILED, others INGESTED | |
| 6 | S2 | URL + fetch date stored | `sample --doc <web doc_id>` | `source_url`, `fetch_date` present | |
| 7 | S2 | Boilerplate removed | `sample --doc <web doc_id>` | no menu / footer / cookie text | |
| 8 | S3 | Single filter | `search "x" --filter doc_id:eq:<id>` | only that document | |
| 9 | S3 | AND / OR | `--filter ... --filter ... --logic or` | union / intersection as expected | |
| 10 | S3 | Invalid filter | `--filter nope:eq:1` | 400 with valid fields | |
| 11 | S3 | No filter | `search "x"` | normal results | |
| 12 | S3 | Postman collection | import `postman/iapc-rag.postman_collection.json`, run | all tests pass | |
| 13 | S4 | Rerank vs no rerank | `eval` | MRR / recall improve | see below |
| 14 | S4 | Reranker failure | set `RERANKER_MODEL` to a model that is not pulled and restart the backend | original order, warning logged | |

## Reranker measurement (`eval -k 5`, from the golden set)

| | no rerank | rerank |
|---|---|---|
| MRR@5 | | |
| recall@5 | | |
| avg added latency per query (ms) | | |

Questions in golden set: ____ (draft: 15; add harder ones). Model tag and digest: ____

## Manual check: 20 random chunks (`sample`)

Mark each chunk readable (y) or garbled (n). Note any file with tables or several columns.

| # | doc_id | page | readable? | note |
|---|---|---|---|---|
| 1 | | | | |
| 2 | | | | |
| 3 | | | | |
| 4 | | | | |
| 5 | | | | |
| 6 | | | | |
| 7 | | | | |
| 8 | | | | |
| 9 | | | | |
| 10 | | | | |
| 11 | | | | |
| 12 | | | | |
| 13 | | | | |
| 14 | | | | |
| 15 | | | | |
| 16 | | | | |
| 17 | | | | |
| 18 | | | | |
| 19 | | | | |
| 20 | | | | |

Product owner sign-off: ____
