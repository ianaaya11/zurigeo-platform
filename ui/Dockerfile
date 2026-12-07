# Enforcement console: static React build served by unprivileged nginx, which also proxies /api to
# enforcement-service. One origin for the browser: no CORS, and the token never leaves it.
#   docker build -t zurigeo/console:local ui
FROM node:22-alpine AS build
WORKDIR /src
COPY package.json package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY . .
RUN npm test && npm run build

FROM nginxinc/nginx-unprivileged:1.27-alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /src/dist /usr/share/nginx/html
USER 101
EXPOSE 8080
