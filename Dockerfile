# Use official OpenJDK base image for building
FROM eclipse-temurin:21-jdk-alpine AS builder

WORKDIR /app

# Copy the Maven project and wrapper
COPY pom.xml .
COPY .mvn .mvn
COPY mvnw .
COPY mvnw.cmd .
COPY checkstyle-rules.xml .
COPY suppressions.xml .
COPY pmd-ruleset.xml .

# Copy the source code
COPY src ./src

# Build the application
RUN ./mvnw clean package -DskipTests

# Unpack it into app.jar and its libraries, which starts faster than the nested jar and is required by the class archive
RUN java -Djarmode=tools -jar target/commerce-api-*.jar extract --destination target/extracted \
    && mv target/extracted/commerce-api-*.jar target/extracted/app.jar

# Use a smaller runtime image
FROM eclipse-temurin:21-jre-alpine

WORKDIR /app

# Create log directory with proper permissions
RUN mkdir -p /app/logs && chmod 755 /app/logs

# Copy the unpacked application from the previous stage; the libraries change less often, so they have their own layer
COPY --from=builder /app/target/extracted/lib lib
COPY --from=builder /app/target/extracted/app.jar app.jar

# Class data sharing: a training run that stops before serving requests archives the loaded classes in app.jsa, so
# the application starts faster. It connects to nothing: the settings below only let the context start without a
# database, and the secret is only a placeholder.
RUN OAUTH2_KEY_ENCRYPTION_SECRET=placeholder-for-the-training-run-only \
    MYSQL_HOST=localhost:3306 MYSQL_USER=none MYSQL_PASSWORD=none \
    java -XX:ArchiveClassesAtExit=app.jsa -Dspring.context.exit=onRefresh -Dspring.profiles.active=cloud \
        -Dspring.jpa.database-platform=org.hibernate.dialect.MySQLDialect \
        -Dspring.jpa.properties.hibernate.boot.allow_jdbc_metadata_access=false \
        -jar app.jar \
    && test -s app.jsa

# Define environment variables (runtime only)
ENV SPRING_PROFILES_ACTIVE=http
ENV SSL_PASSWORD=changeit
ENV LOG_PATH=/app/logs
ENV LOG_ARCHIVE=/app/logs/archive

# Create log archive directory
RUN mkdir -p ${LOG_ARCHIVE}

# Expose ports (HTTP: 8080, HTTPS: 8443)
EXPOSE 8080 8443

# Create volume for persistent logs
VOLUME /app/logs

# Entry script to handle SSL dynamically
COPY docker-entry.sh /docker-entry.sh
RUN chmod +x /docker-entry.sh

# Use the entrypoint script to configure SSL
ENTRYPOINT ["/docker-entry.sh"]