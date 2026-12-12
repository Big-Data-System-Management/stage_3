FROM maven:3.9.9-eclipse-temurin-17 AS build
WORKDIR /src
COPY . .
RUN --mount=type=cache,target=/root/.m2 mvn -B -q -DskipTests -Pintegration package

FROM eclipse-temurin:17-jre
LABEL org.opencontainers.image.source="https://github.com/Big-Data-System-Management/stage_3"
LABEL org.opencontainers.image.description="Stage 3 worker: ingestion, indexing, search, feeder and the load generator, selected with ROLE"
WORKDIR /app
COPY --from=build /src/services/ingestion-service/target/ingestion-service-1.0.0.jar ingestion.jar
COPY --from=build /src/services/indexing-service/target/indexing-service-1.0.0.jar indexing.jar
COPY --from=build /src/services/search-service/target/search-service-1.0.0.jar search.jar
COPY --from=build /src/services/feeder/target/feeder-1.0.0.jar feeder.jar
COPY --from=build /src/services/integration/target/integration-1.0.0.jar loadgen.jar
COPY devops/benchmark/queries.txt queries.txt
COPY docker/entrypoint.sh /usr/local/bin/entrypoint.sh
RUN chmod +x /usr/local/bin/entrypoint.sh
ENV JAVA_OPTS="-Xmx2g"
EXPOSE 7001 7002 7003
ENTRYPOINT ["entrypoint.sh"]
