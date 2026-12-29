# syntax=docker/dockerfile:1.29.0
#
# Aether Proposals: one jar with the browser application, on a Java runtime.
#
# The jar comes from one of two places, chosen with the build argument JAR_SOURCE:
#
#   source (the default)  built in here from the checkout, so a server needs Docker and the sources, but no Java,
#                         Maven, Node.js or registry: docker compose -f compose.yaml -f compose.build.yaml build
#   dist                  taken from dist/proposals-server-<version>.jar, exactly as a GitHub release carries it. The
#                         published image is built this way, so it holds the very jar the release lists in SHA256SUMS.
#
# The tests do not run here; CI runs them for the same commit. Both jar stages run on the architecture of the building
# machine, since a jar is the same everywhere, and the last stage only copies files: an image for another processor
# architecture needs no emulation.
#
# Every base image is pinned: the tag says what it is, the digest decides. The Dockerfile frontend in the first line is
# pinned to one release, so a new frontend never changes how this file is read.

ARG JAR_SOURCE=source

# ---------------------------------------------------------------------------------------------
# Node.js builds the browser application. Nothing of it reaches the last stage.
# ---------------------------------------------------------------------------------------------
FROM --platform=$BUILDPLATFORM node:22.24.0-trixie-slim@sha256:45721e27b64d8e502e2f73c1662ecc4ec1e21da6c750402cbff7b508b4e42298 AS node

# ---------------------------------------------------------------------------------------------
# The jar, built from the sources.
# ---------------------------------------------------------------------------------------------
FROM --platform=$BUILDPLATFORM maven:3.10.3-eclipse-temurin-25-noble@sha256:e865923b6f843aadcfbb825fddd300663cbfac4cb689925f200ce20e061090a8 AS jar-source

COPY --from=node /usr/local/bin/node /usr/local/bin/node
COPY --from=node /usr/local/lib/node_modules/npm /usr/local/lib/node_modules/npm
RUN ln -s ../lib/node_modules/npm/bin/npm-cli.js /usr/local/bin/npm

WORKDIR /source
COPY . .
RUN --mount=type=cache,target=/root/.m2/repository --mount=type=cache,target=/root/.npm \
    mvn -B -ntp package -DskipTests -Dproposals.web.script=build \
    && install -D -m 0644 proposals-server/target/proposals-server-*.jar /result/proposals.jar

# ---------------------------------------------------------------------------------------------
# The jar of a release, from dist/.
# ---------------------------------------------------------------------------------------------
FROM --platform=$BUILDPLATFORM eclipse-temurin:25.0.5.1_2-jre-noble@sha256:e1f573688f5faf6da5726c0edc3a52bfd8b160f512532ba3aa5a37a79d5c9ffb AS jar-dist

COPY dist/ /dist/
RUN set -eu; \
    set -- /dist/proposals-server-*.jar; \
    if [ "$#" -ne 1 ] || [ ! -f "$1" ]; then echo "dist/ must hold exactly one proposals-server-<version>.jar" >&2; exit 1; fi; \
    install -D -m 0644 "$1" /result/proposals.jar

# The stage JAR_SOURCE names; BuildKit builds only that one.
FROM jar-${JAR_SOURCE} AS jar

# ---------------------------------------------------------------------------------------------
# The image.
# ---------------------------------------------------------------------------------------------
FROM eclipse-temurin:25.0.5.1_2-jre-noble@sha256:e1f573688f5faf6da5726c0edc3a52bfd8b160f512532ba3aa5a37a79d5c9ffb

ARG VERSION=dev
ARG REVISION=unknown

LABEL org.opencontainers.image.title="Aether Proposals" \
      org.opencontainers.image.description="A self-hosted workshop for the proposal process of software projects" \
      org.opencontainers.image.url="https://github.com/aether-framework/aether-proposals" \
      org.opencontainers.image.source="https://github.com/aether-framework/aether-proposals" \
      org.opencontainers.image.documentation="https://github.com/aether-framework/aether-proposals/blob/main/README.md" \
      org.opencontainers.image.vendor="Splatgames.de Software" \
      org.opencontainers.image.licenses="Apache-2.0" \
      org.opencontainers.image.version="${VERSION}" \
      org.opencontainers.image.revision="${REVISION}"

# Every file belongs to root, so the server cannot change them. It writes to /tmp only; everything it keeps is in
# PostgreSQL.
WORKDIR /opt/proposals
COPY LICENSE NOTICE ./
COPY --chmod=0755 deploy/healthcheck.sh ./
COPY --from=jar /result/proposals.jar ./

# A number without a name or a home, and without rights.
USER 10001:10001

EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=10s --start-period=120s --start-interval=2s --retries=3 \
  CMD ["/opt/proposals/healthcheck.sh"]

# Java is process 1 itself, so it receives the SIGTERM of a stop. The heap takes at most 60 % of the container's memory
# limit. A server that ran out of memory ends, and the restart policy starts a fresh one.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=60.0", "-XX:+ExitOnOutOfMemoryError", "-jar", "proposals.jar"]
