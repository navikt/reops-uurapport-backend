# Stage 1: Build the jar
# Eclipse Temurin JDK 25, the same JDK as CI (setup-java, distribution temurin).
# Only used to build. The runtime image below has a JRE and no build tools.
FROM eclipse-temurin:25-jdk AS builder
WORKDIR /build

COPY gradlew gradlew
COPY gradle gradle
RUN ./gradlew --version

# Cache dependencies (changes only when the build files or version catalog change)
COPY build.gradle.kts settings.gradle.kts ./
RUN ./gradlew dependencies --no-daemon || true

COPY src src
# Skips tests, since they run in CI before the image is built.
RUN ./gradlew shadowJar --no-daemon

# Stage 2: Runtime image
FROM europe-north1-docker.pkg.dev/cgr-nav/pull-through/nav.no/jre:openjdk-26
LABEL maintainer="team-researchops"
COPY --from=builder /build/build/libs/app.jar app.jar
EXPOSE 8080
CMD ["-jar","app.jar"]
