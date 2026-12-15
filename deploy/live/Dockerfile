# The whole demo in one container, for the public link. Build it from the project folder:
#   docker build -f deploy/live/Dockerfile -t traceguard-live .
# Set JUDGE_PASSWORD when running it. Without it the site is read-only.
FROM maven:3.9-eclipse-temurin-25 AS server
WORKDIR /app
COPY server .
RUN mvn -q -B package

FROM node:22-alpine AS web
WORKDIR /app
COPY web .
RUN npm ci && npm run build

FROM postgres:16-bookworm
RUN apt-get update && apt-get install -y --no-install-recommends nginx-light git openssl ca-certificates libstdc++6 \
    && rm -rf /var/lib/apt/lists/* && useradd -m -u 1000 app && install -d -o app /app
COPY --from=eclipse-temurin:25-jre /opt/java/openjdk /opt/java/openjdk
COPY --from=node:22-bookworm-slim /usr/local/bin/node /usr/local/bin/node
COPY --from=openpolicyagent/opa:1.4.2 /opa /usr/local/bin/opa
ENV JAVA_HOME=/opt/java/openjdk
ENV PATH=/opt/java/openjdk/bin:/usr/lib/postgresql/16/bin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
WORKDIR /app
COPY --chown=app . .
COPY --chown=app --from=server /app/target/traceguard-server-0.1.0.jar server.jar
COPY --chown=app --from=web /app/dist web/dist
USER app
EXPOSE 7860
ENTRYPOINT ["bash", "/app/deploy/live/start.sh"]
