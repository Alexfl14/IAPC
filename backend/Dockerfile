# ---- build stage: no local Maven/JDK needed, `docker compose up --build` is enough ----
FROM eclipse-temurin:25-jdk-noble AS build
WORKDIR /build
COPY .mvn .mvn
COPY mvnw pom.xml ./
# mvnw may have Windows (CRLF) line endings
RUN sed -i 's/\r$//' mvnw && chmod +x mvnw && ./mvnw -q -B dependency:go-offline
COPY src src
RUN ./mvnw -q -B -DskipTests package && cp target/backend-*.jar /build/app.jar

# ---- runtime stage ----
FROM eclipse-temurin:25-jre-noble
WORKDIR /app
COPY --from=build /build/app.jar app.jar
EXPOSE 8081
ENTRYPOINT ["java", "-jar", "app.jar"]
