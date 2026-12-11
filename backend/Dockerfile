# =====================================================================
# Stage 1: Build Spring Boot executable JAR (JDK 21)
# =====================================================================
FROM eclipse-temurin:21-jdk-jammy AS builder

WORKDIR /workspace

# Tách riêng lớp tải Gradle Wrapper & dependencies để tận dụng Docker layer cache
COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle ./gradle
RUN sed -i 's/\r$//' gradlew && chmod +x gradlew && ./gradlew dependencies --no-daemon || true

# Biên dịch mã nguồn Kotlin và đóng gói bootJar
COPY src ./src
RUN ./gradlew bootJar --no-daemon -x test \
    && rm -f build/libs/*-plain.jar \
    && cp build/libs/*.jar /workspace/app.jar

# =====================================================================
# Stage 2: Minimal Production Runtime (JRE 21 + Non-root user)
# =====================================================================
FROM eclipse-temurin:21-jre-jammy

ENV TZ=Asia/Ho_Chi_Minh \
    PORT=3000 \
    UPLOAD_DIR=/app/uploads \
    # Giới hạn bộ nhớ an toàn cho cả gói Cloud 512MB RAM (Render / Railway / Fly.io) lẫn Docker Local
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=70.0 -XX:MaxMetaspaceSize=160m -Dfile.encoding=UTF-8"

RUN groupadd --system ecosnap \
    && useradd --system --gid ecosnap --create-home --home-dir /app ecosnap \
    && mkdir -p /app/uploads/scans /app/uploads/avatars /app/uploads/models \
    && chown -R ecosnap:ecosnap /app

WORKDIR /app
COPY --from=builder --chown=ecosnap:ecosnap /workspace/app.jar /app/app.jar

USER ecosnap

EXPOSE 3000

HEALTHCHECK --interval=30s --timeout=5s --start-period=40s --retries=3 \
    CMD curl -fsS "http://127.0.0.1:${PORT}/api/v1/health" || exit 1

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
