# Stories 2, 3 and 4: Task 1 of each

| Story | Task 1 | Endpoint | Menu |
|---|---|---|---|
| 2 | Internet ingestion | `POST /api/ingestion/internet`, `POST /api/ingestion/url` | 2, 3 |
| 3 | Safe metadata filtering | `GET /api/search`, `POST /api/verify` with `filter` parameters | 6, 7 |
| 4 | Reranker | `GET /api/search`, `POST /api/verify`, `POST /api/eval/rerank` | 6, 7, 8 |

Setup and the configuration table are in [README.md](README.md); PDF ingestion is in [STORY-1.md](STORY-1.md).

---

## Story 2, Task 1: Internet ingestion

| Criterion | How |
|---|---|
| A web page, a remote PDF and one third-party repository's docs are ingested | source types `web`, `pdf`, `repo` (GitHub docs folder, `.md` / `.mdx`). The three sources in `application.yaml` are a Spring AI docs page, the arXiv paper 1706.03762 and the `docs` folder of `github.com/ollama/ollama`. Change them under `app.rag.internet.sources` (rebuild the backend), or ingest any single URL with menu 3 / `url`. |
| Boilerplate is removed | web pages: navigation, header, footer, aside, scripts, forms, dialogs, and elements whose class or id looks like a cookie banner, consent, menu, sidebar, breadcrumb, social, advert; only the readable blocks (headings, paragraphs, lists, tables, code) of the main content are kept. Repo markdown: front matter, badges and images, HTML/JSX tags and link targets are stripped. |
| Source URL and fetch date are stored | every chunk of an internet source has `source_url` and `fetch_date` (UTC, ISO-8601) next to the standard metadata. |
| One failed source is logged and does not stop the batch | each source runs on its own; a failure is logged as an error and returned as `FAILED` with the reason, the others continue. The last configured source is broken on purpose to show this. |

How the standard metadata is filled for internet sources: `doc_id` is a slug of the URL (for repo files: owner, repo and path),
`source` is the host (web), the file name (PDF) or `owner/repo/path` (repo), `page` is 1 for web and repo content (the real page
for PDFs), `checksum` is the SHA-256 of the cleaned text (web, repo) or of the file (PDF). Fetching the same source again with unchanged
content is skipped; changed content replaces the old chunks and raises `version`.

Configuration (`app.rag.internet.*`): `sources`, `timeout-seconds` (20), `user-agent`, `repo-max-files` (3 files per repo, to keep
the first run short). The backend container needs outbound internet access. GitHub's unauthenticated API is used (60 requests per hour).

---

## Story 3, Task 1: Safe metadata filtering

| Criterion | How |
|---|---|
| URL parameters are parsed into a validated filter object; raw strings never reach the vector database | `SearchFilter.parse` turns the parameters into a `Parsed` object (logic + conditions with typed values). Only this object is converted to a vector store expression (`FilterExpressionBuilder`). No string from the URL is ever passed as an expression. |
| Only whitelisted fields and operators | fields and operators below; anything else is rejected |
| An invalid filter returns 400 listing the valid fields | body: `{"error": "...", "validFields": {field: [operators]}, "syntax": "..."}` |
| AND / OR multi-variable filters work; a committed Postman collection demonstrates them | `logic=and` (default) or `logic=or`; collection: [postman/iapc-rag.postman_collection.json](postman/iapc-rag.postman_collection.json) (with test scripts) |
| A null filter falls through to the standard flow | no `filter` parameter: the vector store gets no filter expression at all |

Syntax: `filter=field:operator:value`, repeated for several conditions; `logic=and|or`; `in` takes comma-separated values.
Example: `GET /api/search?query=results&filter=doc_id:eq:alpha&filter=page:lte:5&logic=and`

| Field | Type | Operators |
|---|---|---|
| `doc_id`, `source`, `source_url`, `checksum` | text | `eq`, `ne`, `in` |
| `version`, `page`, `chunk_index` | whole number | `eq`, `ne`, `gt`, `gte`, `lt`, `lte`, `in` |

Limits: at most 10 conditions, 50 values per `in`, 500 characters per value. `logic` applies to all conditions of the request
(no nesting). `/api/verify` accepts the same parameters. Note: the old `POST /api/internal-qa/ask?filter=` endpoint is a legacy
lab endpoint that hands a raw string to the vector store; it is **not** covered by this story (see "Left as it is" below).

---

## Story 4, Task 1: Reranker

| Criterion | How |
|---|---|
| Retrieve a wider top-N, rerank down to top-k | `app.rag.rerank.top-n` (20) candidates are retrieved, the local chat model rates each 0-10 for the question, the best `top-k` (5) are kept. Ties keep the vector order. |
| Golden set shows measured improvement in MRR or recall@k | `POST /api/eval/rerank?k=5` (menu 8 / `eval`) runs [backend/src/main/resources/eval/golden-set.json](backend/src/main/resources/eval/golden-set.json) with and without reranking, from the same candidates, and reports MRR@k, recall@k and the added latency. **The numbers have to be measured on your machine and recorded in [backend/VERIFICATION.md](backend/VERIFICATION.md); the improvement is not guaranteed.** |
| Model version pinned, added latency documented | the reranker uses the pinned chat model `OLLAMA_CHAT_MODEL=llama3.2:3b` (an exact tag, not `latest`). Record its digest from `ollama list` in VERIFICATION.md. The added latency is one model call per candidate (20 per query), reported by the evaluation as `avgRerankMillisPerQuery`. |
| If the reranker fails, the original order is kept | any error (model down, timeout) is logged as a warning and the first top-k of the vector order are returned. An unreadable score for one passage ranks that passage last. |

Switch reranking off with `RERANK_ENABLED=false` in `.env` (rebuild/restart the backend), or per request with `rerank=false`.

About the golden set: it has 15 draft questions, one per PDF, written from the file names (plus one with the figures
"Coverage 40.7 / Lookahead 38.6"). Questions that mirror a title are easy for plain vector search, so they can leave little room for
improvement. Replace or extend them with harder questions (specific facts from the text) and the correct `doc_id` before presenting results.

---

## Tests

34 JUnit 5 + Mockito tests; Qdrant, the network and the language model are replaced by stand-ins, the PDFs are generated.
Run: `cd backend; .\mvnw.cmd test` (JDK 25). They were written without a compile and test run in the authoring environment.

| Test class | Success path | Failure path |
|---|---|---|
| `RagIngestionServiceTest` | full metadata schema; no duplicates on re-run; changed file replaces old chunks | failed write is logged and cleaned up, the other PDF still ingests |
| `TextCleanerTest` | split decimals, ligatures, hyphenation repaired | normal text left alone |
| `InternetIngestionServiceTest` | web page + remote PDF + repo docs ingested with `source_url` and `fetch_date`; navigation, footer and cookie banner removed; markdown cleaned; same page twice = no duplicates | one failed source does not stop the batch; unknown source type |
| `HtmlExtractorTest` | boilerplate removed without a `<main>` element | |
| `SearchFilterTest` | single, AND, OR, `in`, colon in value, null filter | unknown field, wrong operator for the type, bad number, malformed, raw expression strings |
| `RetrievalServiceTest` | null filter sends no filter; validated filter is passed on; top-20 reranked to top-5; rerank switch | reranker failure keeps the vector order |
| `RerankerServiceTest` | reorders by score and keeps top-k; ties keep order | model failure keeps the original order; unreadable score ranks last |
| `EvaluationServiceTest` | MRR and recall go up when the right document is moved up | |
| `FakeNewsVerificationServiceTest` | | empty retrieval answers UNVERIFIABLE with 0 passages |

---

## Left as it is (not part of these stories)

Eureka server and registration, nginx gateway, Docker Compose stack, claim verification with verdicts (`/api/verify`), free Q&A
(`/api/chat`), the PDF folder watcher and poller, start-all / stop-all scripts, the legacy controllers
(`AiController`, `OllamaChatController`, `InternalQAController`, `DocumentChatController`) and old lab leftovers
(`backend/docker`, `backend/additional`, `requests.http`, logs, the nested `IAPC/` copy).
Code of removed features (manifest, delete, reconcile, re-index) was moved to `backend/_to_delete/`; delete that folder when you are sure.

## Known limits

- The reranker is an LLM judge, not a trained cross-encoder: slower, and a 3B model can score unevenly.
- Reranking makes every query slower (about 20 extra model calls); on CPU that can be tens of seconds.
- Internet ingestion handles static HTML only (no JavaScript rendering), GitHub repos only, and `.md` / `.mdx` docs.
