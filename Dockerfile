# Stage 1: Build the jar
# Official Maven image with Eclipse Temurin JDK 25, the same JDK as CI (setup-java, distribution temurin).
# Only used to build. The runtime image below has a JRE and no build tools.
FROM maven:3-eclipse-temurin-25 AS builder
WORKDIR /build

# Cache dependencies (changes only when pom.xml or Maven settings change)
COPY pom.xml ./
COPY .mvn .mvn
RUN mvn dependency:go-offline --batch-mode --settings .mvn/settings.xml || true

COPY src src
# Skips tests, since they run in CI before the image is built.
RUN mvn package -DskipTests --batch-mode --settings .mvn/settings.xml

# Stage 2: Runtime image
FROM europe-north1-docker.pkg.dev/cgr-nav/pull-through/nav.no/jre:openjdk-26
LABEL maintainer="team-researchops"
COPY --from=builder /build/target/app.jar app.jar
EXPOSE 8080
CMD ["-jar","app.jar"]
