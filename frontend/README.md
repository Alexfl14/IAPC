# Frontend Terminal Client

The frontend is a small Java 21 command-line client (Maven module `rag-cli`, one dependency: Jackson) for the IAPC RAG
backend. It has no graphical interface and runs in a Docker container in the `cli` Compose profile, so nothing has to be
installed on the host.

For system setup and configuration, see the [root README](../README.md).

## Code

| File | Role |
|---|---|
| `src/main/java/com/example/cli/Cli.java` | menu, one-shot commands, output formatting |
| `src/main/java/com/example/cli/Api.java` | JSON over HTTP (JDK `HttpClient`); every failure is returned as `{"error": ...}` |
| `pom.xml` | builds one runnable jar (`target/rag-cli.jar`) with the shade plugin |
| `Dockerfile` | multi-stage: Maven build, then a plain JRE image |

## Run

From the repository root:

```powershell
docker compose --profile cli build frontend
docker compose run --rm frontend
```

You can also pass a command directly:

```powershell
docker compose run --rm frontend pdfs
docker compose run --rm frontend docs
docker compose run --rm frontend internet
docker compose run --rm frontend url web https://example.com/page
docker compose run --rm frontend url repo https://github.com/ollama/ollama --path docs
docker compose run --rm frontend sample -n 20
docker compose run --rm frontend search "attention" --filter doc_id:eq:<id> --filter page:lte:5 --logic and
docker compose run --rm frontend verify "the claim to check" --no-rerank
docker compose run --rm frontend eval -k 5
```

The container sends requests to `http://nginx:80/api`. This is configured by the `BACKEND_URL` environment variable.

## Menu

| # | Entry |
|---|---|
| 1 | Ingest PDF folder |
| 2 | Ingest internet sources: you enter type + URL one by one, an empty type starts the batch (the `internet` command runs the configured ones instead) |
| 3 | Ingest one URL |
| 4 | List documents |
| 5 | Sample 20 random chunks |
| 6 | Verify a claim |
| 7 | Evaluate the reranker |
| 0 | Exit |

## Commands

| Command | Purpose |
|---|---|
| `pdfs` | Ingest new and changed PDFs from the folder |
| `docs` | List indexed documents (version, chunks, source) |
| `internet` | Ingest the sources in `app.rag.internet.sources` |
| `url <web\|pdf\|repo> <url> [--path p]` | Ingest a single URL |
| `sample [-n 20] [--doc <doc-id>]` | Random chunks printed in full, for the manual text-quality check |
| `search "text" [--filter f:op:v ...] [--logic and\|or] [--no-rerank]` | Filtered search; prints the valid fields on a 400 |
| `verify "claim" [--filter ...] [--logic ...] [--no-rerank]` | Verdict and evidence for a claim |
| `eval [-k 5]` | MRR@k and recall@k with and without reranking, plus added latency |

Filter syntax and fields: [../STORIES-2-4.md](../STORIES-2-4.md).

## Local development

With JDK 21+ and Maven, and nginx published on port 8088:

```powershell
cd frontend
mvn package
$env:BACKEND_URL="http://localhost:8088/api"
java -jar target\rag-cli.jar
```
