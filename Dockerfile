FROM eclipse-temurin:25-jdk AS build
WORKDIR /app
COPY gradlew gradle.properties *.kts ./
COPY gradle gradle
RUN ./gradlew --version
COPY src src
# Os testes sobem os próprios serviços no Docker; rodam com "docker compose run --rm tests".
RUN ./gradlew build -x test --no-daemon --console=plain

FROM eclipse-temurin:25-jre
RUN useradd --system --uid 10001 --no-create-home jandaira
WORKDIR /app
COPY docker/entrypoint.sh /entrypoint.sh
COPY --from=build /app/build/quarkus-app ./
USER 10001
EXPOSE 8080
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=60"
ENTRYPOINT ["/entrypoint.sh"]
CMD ["java", "-jar", "quarkus-run.jar"]
