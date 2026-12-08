# Eureka Service Discovery

This module runs a Spring Boot Netflix Eureka server for service discovery.

For full-stack startup and Docker configuration, see the [root README](../README.md).

## Runtime

- Java: 25
- Spring Boot: 4.0.8
- Default port: `8761`
- Docker service name: `eureka-server`
- Dashboard: `http://localhost:8761`

Start as part of the stack:

```powershell
docker compose up -d --build eureka-server
```

Run locally:

```powershell
cd eureka-server
.\mvnw.cmd spring-boot:run
```

The backend registers with Eureka through the `EUREKA_CLIENT_SERVICEURL_DEFAULTZONE` environment variable.
The Docker Compose network uses `http://eureka-server:8761/eureka/`.
The backend registers as `rag-backend`: check it on the dashboard, or through nginx at `http://localhost:8088/eureka/apps`.
