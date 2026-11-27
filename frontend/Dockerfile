# ---- build stage: no local Maven/JDK needed, `docker compose --profile cli build frontend` is enough ----
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml .
RUN mvn -q -B dependency:go-offline
COPY src src
RUN mvn -q -B package

# ---- runtime stage ----
FROM eclipse-temurin:21-jre-noble
WORKDIR /app
COPY --from=build /build/target/rag-cli.jar cli.jar
# ENTRYPOINT (not CMD) so `docker compose run --rm frontend verify "..."` passes the args to the client
ENTRYPOINT ["java", "-jar", "cli.jar"]
