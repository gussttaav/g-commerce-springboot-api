#!/bin/sh

# Managed platforms (docs/CLOUD_RUN.md): the platform handles HTTPS and collects the console logs. The JVM replaces
# this shell, so it gets the platform's termination signal and shuts down gracefully. Instances start often and live
# briefly, so the JVM only uses its fast compiler, which about halves the startup time.
if [ "$SPRING_PROFILES_ACTIVE" = "cloud" ]; then
  exec java -XX:SharedArchiveFile=app.jsa -XX:TieredStopAtLevel=1 -jar app.jar
fi

# Ensure log directories exist with proper permissions
mkdir -p ${LOG_PATH}
mkdir -p ${LOG_ARCHIVE}
chmod -R 755 ${LOG_PATH}

# Set the correct profile dynamically
if [ "$SPRING_PROFILES_ACTIVE" = "https" ] && [ -f "/certs/keystore.p12" ]; then
  echo "SSL certificate found. Running in HTTPS mode..."
  java -XX:SharedArchiveFile=app.jsa -jar app.jar \
    --spring.profiles.active=https \
    --server.ssl.key-store=file:/certs/keystore.p12 \
    --server.ssl.key-store-password=$SSL_PASSWORD \
    --logging.file.path=${LOG_PATH} \
    --logging.file.name=${LOG_PATH}/g-commerce-api.log
else
  echo "No SSL certificate found. Running in HTTP mode..."
  java -XX:SharedArchiveFile=app.jsa -jar app.jar \
    --spring.profiles.active=http \
    --logging.file.path=${LOG_PATH} \
    --logging.file.name=${LOG_PATH}/g-commerce-api.log
fi