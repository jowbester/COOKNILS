# Kochbuch-Server mit Weboberfläche und Texterkennung.
# Bauen:  docker build -t kochbuch .
# Starten: docker run -d -p 8080:8080 -v kochbuch-daten:/data kochbuch

# ---- Weboberfläche ----
FROM node:24-alpine AS web
WORKDIR /src/web
COPY web/package.json web/package-lock.json ./
RUN npm ci
COPY web/ ./
RUN npm run check && npm test && npm run build

# ---- Server ----
FROM eclipse-temurin:21-jdk AS server
ARG VERSION_NAME=dev
ENV VERSION_NAME=${VERSION_NAME}
WORKDIR /src
COPY gradlew ./
COPY gradle/ gradle/
COPY core/ core/
COPY server/ server/
COPY --from=web /src/web/dist web/dist
RUN chmod +x gradlew && ./gradlew --no-daemon -p server test installDist

# ---- Laufzeit ----
FROM eclipse-temurin:21-jre
RUN apt-get update \
    && apt-get install -y --no-install-recommends tesseract-ocr tesseract-ocr-deu tesseract-ocr-eng \
    && rm -rf /var/lib/apt/lists/* \
    && useradd --system --uid 10001 --home /data kochbuch \
    && mkdir -p /data && chown kochbuch /data
COPY --from=server /src/server/build/install/kochbuch-server /app
ENV KOCHBUCH_DATA=/data \
    PORT=8080 \
    JAVA_OPTS="-XX:MaxRAMPercentage=60"
USER kochbuch
VOLUME /data
EXPOSE 8080
HEALTHCHECK --interval=1m --timeout=5s --start-period=30s \
    CMD bash -c 'exec 3<>/dev/tcp/127.0.0.1/${PORT} && printf "GET /api/setup HTTP/1.0\r\n\r\n" >&3 && grep -q "200 OK" <&3'
CMD ["/app/bin/kochbuch-server"]
