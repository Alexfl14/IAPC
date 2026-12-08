# Nginx API Gateway

Nginx is the single HTTP entry point for the IAPC Docker network.

For system startup and architecture, see the [root README](../README.md).

## Routes

| Public route | Destination |
|---|---|
| `http://localhost:8088/api/*` | Spring backend at `backend:8081/api/*` |
| `http://localhost:8088/eureka/*` | Eureka server at `eureka-server:8761/eureka/*` |
| `http://localhost:8088/healthz` | Nginx liveness response |

The gateway listens internally on port `80` and is published on host port `8088`. It is the only way to reach the API from outside
the Docker network: the terminal client (`http://nginx:80/api`), Postman and the start script all go through it, and the backend
port `8081` is not published.

## Build and run

```powershell
docker compose up -d --build nginx
```

The configuration is in `nginx.conf`. API proxy timeouts are 900 seconds, and 3600 seconds for `/api/ingestion/*` and
`/api/eval/*`, because local Ollama inference (embeddings, reranking, verdicts) on CPU can take much longer than the
default reverse-proxy timeout.
