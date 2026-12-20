# Stage 1: Build the app jar and collect the dependency jars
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
# installDist puts the app jar and every dependency jar in lib/. The app jar is moved out
# so the dependencies get their own image layer, which is reused while they are unchanged.
RUN ./gradlew installDist --no-daemon \
    && mv build/install/uurapport-backend/lib/app.jar build/app.jar

# Stage 2: Runtime image
FROM europe-north1-docker.pkg.dev/cgr-nav/pull-through/nav.no/jre:openjdk-26
LABEL maintainer="team-researchops"
COPY --from=builder /build/build/install/uurapport-backend/lib /app/lib
COPY --from=builder /build/build/app.jar /app/app.jar
EXPOSE 8080
# The app jar comes first on the classpath, so its resources (such as logback.xml) win.
CMD ["-cp","/app/app.jar:/app/lib/*","accessibility.reporting.tool.AppKt"]
