# syntax=docker/dockerfile:1
# =========================================================
# Frontend image: Vite build → nginx 정적 서빙 + /api reverse proxy
#  - 환경별 값은 런타임에 env.js 로 주입 (이미지 1개로 dev/stg/prod 배포)
#  - 폐쇄망: NODE_IMAGE/NGINX_IMAGE 를 사내 registry 로, npm registry 는 .npmrc 로 사내 Nexus 지정
# =========================================================
ARG NODE_IMAGE=node:22-alpine
ARG NGINX_IMAGE=nginx:1.29-alpine

FROM ${NODE_IMAGE} AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci --no-audit --no-fund
COPY . .
RUN npm run build

FROM ${NGINX_IMAGE} AS runtime
COPY nginx/default.conf.template /etc/nginx/templates/default.conf.template
COPY nginx/40-generate-env-js.sh /docker-entrypoint.d/40-generate-env-js.sh
COPY --from=build /app/dist /usr/share/nginx/html
RUN chmod +x /docker-entrypoint.d/40-generate-env-js.sh

# nginx 공식 이미지의 envsubst 템플릿 기능으로 BACKEND_URL 치환
ENV BACKEND_URL=http://backend:8080 \
    APP_TITLE="FDE Template" \
    API_BASE_URL=""

EXPOSE 80
