# syntax=docker/dockerfile:1

FROM maven:3.10.2-eclipse-temurin-25-noble AS build
WORKDIR /workspace
# Dependências antes do código: a camada só é refeita quando o pom.xml muda.
COPY pom.xml .
RUN --mount=type=cache,target=/root/.m2 mvn -B -ntp dependency:go-offline
COPY src src
# Testes rodam no pipeline (mvn verify com Testcontainers); a imagem só empacota.
RUN --mount=type=cache,target=/root/.m2 mvn -B -ntp -DskipTests package \
    && java -Djarmode=tools -jar target/revolving-credit-modulith-*.jar extract --destination extracted \
    && mv extracted/revolving-credit-modulith-*.jar extracted/app.jar

FROM eclipse-temurin:25.0.5.1_2-jre-noble
RUN groupadd --system app && useradd --system --gid app --no-create-home app
WORKDIR /app
COPY --from=build /workspace/extracted/lib lib
COPY --from=build /workspace/extracted/app.jar app.jar
USER app
ENV JAVA_TOOL_OPTIONS="-Duser.timezone=UTC -XX:MaxRAMPercentage=75"
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
