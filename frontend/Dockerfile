# syntax=docker/dockerfile:1
# =========================================================
# Frontend image: Vite build → non-root nginx 정적 서빙 + /api reverse proxy
#  - 환경별 값은 런타임에 env.js 로 주입 (이미지 1개로 dev/stg/prod 배포)
#  - 폐쇄망: NODE_IMAGE/NGINX_IMAGE 를 사내 registry 로, npm 설정은 npmrc 빌드 시크릿으로 전달
# =========================================================
ARG NODE_IMAGE=node:22-alpine
ARG NGINX_IMAGE=nginxinc/nginx-unprivileged:1.29-alpine

FROM ${NODE_IMAGE} AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN --mount=type=cache,target=/root/.npm \
    --mount=type=secret,id=npmrc,target=/root/.npmrc \
    npm ci --no-audit --no-fund
COPY . .
RUN npm run build

FROM ${NGINX_IMAGE} AS runtime
USER root
RUN mkdir -p /etc/nginx/templates && chmod 755 /etc/nginx/templates
COPY --chmod=644 nginx/default.conf.template /etc/nginx/templates/default.conf.template
COPY --chmod=755 nginx/25-real-ip.sh /docker-entrypoint.d/25-real-ip.sh
COPY --chmod=755 nginx/30-security-headers.sh /docker-entrypoint.d/30-security-headers.sh
COPY --chmod=755 nginx/40-generate-env-js.sh /docker-entrypoint.d/40-generate-env-js.sh
COPY --from=build --chown=101:101 /app/dist /usr/share/nginx/html
RUN chown 101:101 /usr/share/nginx/html
USER 101

# nginx 공식 이미지의 envsubst 템플릿 기능으로 치환 (정의된 환경변수만 치환되므로 기본값 필수)
#  RATE_LIMIT_*  : IP 당 요청 제한 (nginx limit_req 형식 - 10r/m = 분당 10회, 30r/s = 초당 30회)
#  TRUSTED_PROXIES: nginx 앞 LB/프록시 대역 (쉼표 구분 CIDR). 지정 시 X-Forwarded-For 의 실제 사용자 IP 기준
#  HSTS_MAX_AGE  : HTTPS 운영 시 Strict-Transport-Security max-age (예: 31536000). HTTP/로컬은 0
ENV BACKEND_URL=http://backend:8080 \
    APP_TITLE="Project Template" \
    API_BASE_URL="" \
    RATE_LIMIT_LOGIN=10r/m \
    RATE_LIMIT_LOGIN_BURST=10 \
    RATE_LIMIT_API=30r/s \
    RATE_LIMIT_API_BURST=60 \
    TRUSTED_PROXIES="" \
    HSTS_MAX_AGE=0

EXPOSE 8080
# 컨테이너 헬스체크: nginx 가 응답하는지 (/healthz, nginx/default.conf.template). alpine 기본 busybox wget 사용
HEALTHCHECK --interval=5s --timeout=3s --start-period=10s --retries=3 CMD wget -q -O /dev/null http://127.0.0.1:8080/healthz || exit 1
