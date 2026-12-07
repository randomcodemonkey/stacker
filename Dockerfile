# Build the SPA into the backend's static resources.
FROM node:22-alpine AS web
WORKDIR /src/frontend
COPY frontend/package.json frontend/package-lock.json ./
# aurora is fetched from its GitHub release, so the build needs the network.
RUN npm ci
COPY frontend/ ./
RUN npm run build

# Build the jar.
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml ./
RUN mvn -q -DskipTests dependency:go-offline
COPY src ./src
COPY --from=web /src/src/main/resources/static ./src/main/resources/static
RUN mvn -q -DskipTests package

# Runtime: JRE plus the docker CLI (with the compose plugin).
FROM docker:cli
RUN apk add --no-cache openjdk21-jre-headless
WORKDIR /app
COPY --from=build /src/target/stacker-*.jar stacker.jar
# Build identity, shown in the footer and served by /api/version.
ARG STACKER_VERSION=dev
ARG STACKER_COMMIT=unknown
ENV STACKER_DATA_DIR=/data \
    STACKER_VERSION=$STACKER_VERSION \
    STACKER_COMMIT=$STACKER_COMMIT
VOLUME /data
EXPOSE 8090 8091
ENTRYPOINT ["java", "-jar", "/app/stacker.jar"]
