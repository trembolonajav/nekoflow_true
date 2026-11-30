ARG UNPACK_IMAGE
ARG NGINX_IMAGE
FROM ${UNPACK_IMAGE} AS unpack

ARG FRONTEND_ZIP=runtime/releases/nekoflow-v2.0.0-rc1-5fa4831/nekoflow-frontend-v2.0.0-rc1-5fa4831.zip
COPY ${FRONTEND_ZIP} /tmp/frontend.zip
RUN mkdir -p /site && unzip -q /tmp/frontend.zip -d /site

FROM ${NGINX_IMAGE}
COPY frontend/nginx.conf.template /etc/nginx/templates/default.conf.template
COPY --from=unpack /site /usr/share/nginx/html

LABEL org.opencontainers.image.title="NekoFlow frontend V2 RC1" \
      org.opencontainers.image.version="v2.0.0-rc1" \
      org.opencontainers.image.revision="5fa4831c7dd0740619703b221d1f589ad5cb9def" \
      org.opencontainers.image.source="https://github.com/trembolonajav/nekoflow_true"

EXPOSE 80
