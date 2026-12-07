# One Dockerfile for every Spring Boot service:
#   ./gradlew build && docker build --build-arg SERVICE=enforcement-service -t zurigeo/enforcement-service .
# The jar is built by Gradle on the host (fast, uses the local cache); the image only runs it.

FROM eclipse-temurin:21-jre AS extract
ARG SERVICE
WORKDIR /work
COPY ${SERVICE}/build/libs/${SERVICE}-*.jar app.jar
# Split into layers so a code change only rebuilds the small "application" layer.
RUN java -Djarmode=tools -jar app.jar extract --layers --launcher --destination extracted

FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 --no-create-home app
WORKDIR /app
COPY --from=extract /work/extracted/dependencies/ ./
COPY --from=extract /work/extracted/spring-boot-loader/ ./
COPY --from=extract /work/extracted/snapshot-dependencies/ ./
COPY --from=extract /work/extracted/application/ ./
USER 10001
# Size the heap from the container's memory limit, not the host's. Set via JAVA_TOOL_OPTIONS (not on the
# command line) so a deployment can override it, e.g. vessel-tracking leaves room for RocksDB off-heap.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
