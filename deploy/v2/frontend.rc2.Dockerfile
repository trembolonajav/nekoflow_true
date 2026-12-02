ARG UNPACK_IMAGE
ARG NGINX_IMAGE
FROM ${UNPACK_IMAGE} AS unpack

ARG FRONTEND_ZIP
COPY ${FRONTEND_ZIP} /tmp/frontend.zip
RUN mkdir -p /site && unzip -q /tmp/frontend.zip -d /site

FROM ${NGINX_IMAGE}
ARG RELEASE_VERSION=v2.0.0-rc2
ARG RELEASE_REVISION=uncommitted
COPY frontend/nginx.conf.template /etc/nginx/templates/default.conf.template
COPY --from=unpack /site /usr/share/nginx/html

LABEL org.opencontainers.image.title="NekoFlow frontend V2 RC2" \
      org.opencontainers.image.version="${RELEASE_VERSION}" \
      org.opencontainers.image.revision="${RELEASE_REVISION}" \
      org.opencontainers.image.source="https://github.com/trembolonajav/nekoflow_true"

EXPOSE 80
