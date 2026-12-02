ARG JAVA_RUNTIME_IMAGE
FROM ${JAVA_RUNTIME_IMAGE}

ARG BACKEND_JAR
ARG RELEASE_VERSION=v2.0.0-rc2
ARG RELEASE_REVISION=uncommitted
WORKDIR /app
COPY ${BACKEND_JAR} /app/app.jar

LABEL org.opencontainers.image.title="NekoFlow backend V2 RC2" \
      org.opencontainers.image.version="${RELEASE_VERSION}" \
      org.opencontainers.image.revision="${RELEASE_REVISION}" \
      org.opencontainers.image.source="https://github.com/trembolonajav/nekoflow_true"

EXPOSE 9090
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
