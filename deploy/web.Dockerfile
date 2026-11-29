# The three web apps built and served by Caddy, which also terminates TLS and passes /api to the backend. Built from
# the repository root: docker build -f deploy/web.Dockerfile --build-arg DRIVER_APP_URL=https://chofer.example.com .
FROM --platform=$BUILDPLATFORM node:24-alpine AS build
WORKDIR /workspace
COPY shared shared
# Dependencies first, in their own layer, so code changes don't reinstall them. One lockfile for the three apps
# (npm workspaces)
COPY package.json package-lock.json ./
COPY panel/package.json panel/
COPY tracking-page/package.json tracking-page/
COPY driver-app/package.json driver-app/
RUN npm ci --no-audit --no-fund
COPY panel panel
COPY tracking-page tracking-page
COPY driver-app driver-app
# Where the panel sends drivers to activate their phone
ARG DRIVER_APP_URL
ENV VITE_DRIVER_APP_URL=$DRIVER_APP_URL
RUN npm run build

FROM caddy:2.10.0-alpine
COPY deploy/Caddyfile /etc/caddy/Caddyfile
COPY --from=build /workspace/panel/dist /srv/panel
COPY --from=build /workspace/tracking-page/dist /srv/tracking-page
COPY --from=build /workspace/driver-app/dist /srv/driver-app
