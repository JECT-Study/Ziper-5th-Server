FROM eclipse-temurin:25-jdk-jammy AS build
WORKDIR /workspace
COPY gradlew build.gradle settings.gradle gradle.properties ./
COPY gradle ./gradle
COPY config/formatter ./config/formatter
COPY src ./src
RUN chmod +x gradlew && SENTRY_UPLOAD=false ./gradlew --no-daemon bootJar

FROM eclipse-temurin:25-jre-jammy AS runtime-base
RUN apt-get update && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --gid 10001 ziper && useradd --uid 10001 --gid ziper --no-create-home ziper
ENV TZ=UTC
WORKDIR /app
USER 10001:10001
EXPOSE 8080
STOPSIGNAL SIGTERM
HEALTHCHECK --interval=10s --timeout=5s --start-period=90s --retries=12 \
    CMD curl --fail --silent --output /dev/null http://127.0.0.1:${PORT:-8080}/livez || exit 1
ENTRYPOINT ["java", "-Duser.timezone=UTC", "--enable-native-access=ALL-UNNAMED", "-jar", "/app/app.jar"]

# Pre-extract libwebp-imageio.so into the read-only image so JNI loads from java.library.path
# even when /tmp is mounted noexec (e.g. read_only: true + Docker tmpfs).
FROM eclipse-temurin:25-jre-jammy AS native-extractor
RUN apt-get update && apt-get install -y --no-install-recommends unzip \
    && rm -rf /var/lib/apt/lists/*

FROM native-extractor AS release-native
COPY build/libs/ziper-server.jar /tmp/app.jar
RUN set -eu; \
    arch="$(uname -m)"; \
    webp_jar="$(unzip -Z1 /tmp/app.jar 'BOOT-INF/lib/webp-imageio-*.jar')"; \
    test "$(printf '%s\n' "$webp_jar" | grep -c .)" -eq 1; \
    unzip -p /tmp/app.jar "$webp_jar" > /tmp/webp-imageio.jar; \
    unzip -p /tmp/webp-imageio.jar "native/Linux/${arch}/libwebp-imageio.so" > /tmp/libwebp-imageio.so; \
    test -s /tmp/libwebp-imageio.so; \
    chmod 0755 /tmp/libwebp-imageio.so; \
    rm -f /tmp/app.jar /tmp/webp-imageio.jar

# Release consumes the already tested JAR without invoking Gradle.
FROM runtime-base AS release
COPY --from=release-native /tmp/libwebp-imageio.so /usr/lib/libwebp-imageio.so
COPY --chown=ziper:ziper build/libs/ziper-server.jar /app/app.jar

FROM native-extractor AS source-native
COPY --from=build /workspace/build/libs/ziper-server.jar /tmp/app.jar
RUN set -eu; \
    arch="$(uname -m)"; \
    webp_jar="$(unzip -Z1 /tmp/app.jar 'BOOT-INF/lib/webp-imageio-*.jar')"; \
    test "$(printf '%s\n' "$webp_jar" | grep -c .)" -eq 1; \
    unzip -p /tmp/app.jar "$webp_jar" > /tmp/webp-imageio.jar; \
    unzip -p /tmp/webp-imageio.jar "native/Linux/${arch}/libwebp-imageio.so" > /tmp/libwebp-imageio.so; \
    test -s /tmp/libwebp-imageio.so; \
    chmod 0755 /tmp/libwebp-imageio.so; \
    rm -f /tmp/app.jar /tmp/webp-imageio.jar

# Local source builds remain available explicitly.
FROM runtime-base AS source
COPY --from=source-native /tmp/libwebp-imageio.so /usr/lib/libwebp-imageio.so
COPY --from=build --chown=ziper:ziper /workspace/build/libs/ziper-server.jar /app/app.jar
