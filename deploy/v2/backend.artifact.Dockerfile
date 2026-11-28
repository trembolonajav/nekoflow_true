ARG JAVA_RUNTIME_IMAGE
FROM ${JAVA_RUNTIME_IMAGE}

ARG BACKEND_JAR=runtime/releases/nekoflow-v2.0.0-rc1-5fa4831/nekoflow-backend-v2.0.0-rc1-5fa4831.jar
WORKDIR /app
COPY ${BACKEND_JAR} /app/app.jar

LABEL org.opencontainers.image.title="NekoFlow backend V2 RC1" \
      org.opencontainers.image.version="v2.0.0-rc1" \
      org.opencontainers.image.revision="5fa4831c7dd0740619703b221d1f589ad5cb9def" \
      org.opencontainers.image.source="https://github.com/trembolonajav/nekoflow_true"

EXPOSE 9090
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
