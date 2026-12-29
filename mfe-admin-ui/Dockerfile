# Multi-stage Dockerfile for mfe-admin-ui (Module Federation remote)
# Build from the mfe-admin-ui directory:
#   docker build -t ias-mfe-admin-ui:0.1.0 ./mfe-admin-ui

# -----------------------------------------------------------------------------
# Stage 1: Build federated remote bundle
# -----------------------------------------------------------------------------
FROM node:22-alpine AS builder

WORKDIR /app

# Install dependencies using the lockfile for reproducible builds
COPY package.json package-lock.json ./
RUN npm ci

# Copy application source
COPY . .

RUN npm run build

# -----------------------------------------------------------------------------
# Stage 2: Serve with unprivileged Nginx (non-root, port 8080, OpenShift ready)
# -----------------------------------------------------------------------------
FROM nginxinc/nginx-unprivileged:1.27-alpine AS runtime

COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=builder /app/dist /usr/share/nginx/html

EXPOSE 8080

CMD ["nginx", "-g", "daemon off;"]
