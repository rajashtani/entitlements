# Multi-stage Dockerfile for web-ui (Host React + Vite + Module Federation app)
# Build from the web-ui directory:
#   docker build -t ias-web-ui:0.1.0 ./web-ui
#
# Override the Module Federation remote entry URL at build time if cross-origin:
#   docker build --build-arg VITE_MFE_ADMIN_URL=https://mfe-admin.example.com/remoteEntry.js \
#     -t ias-web-ui:0.1.0 ./web-ui

# -----------------------------------------------------------------------------
# Stage 1: Build static assets
# -----------------------------------------------------------------------------
FROM node:22-alpine AS builder

WORKDIR /app

# Install dependencies using the lockfile for reproducible builds
COPY package.json package-lock.json ./
RUN npm ci

# Copy application source
COPY . .

# Vite inlines VITE_* variables at build time
ARG VITE_MFE_ADMIN_URL=/mfe-admin/remoteEntry.js
ENV VITE_MFE_ADMIN_URL=${VITE_MFE_ADMIN_URL}

RUN npm run build

# -----------------------------------------------------------------------------
# Stage 2: Serve with unprivileged Nginx (non-root, port 8080, OpenShift ready)
# -----------------------------------------------------------------------------
FROM nginxinc/nginx-unprivileged:1.27-alpine AS runtime

COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=builder /app/dist /usr/share/nginx/html

EXPOSE 8080

CMD ["nginx", "-g", "daemon off;"]
