# Build stage
FROM eclipse-temurin:17-jdk-alpine AS build
WORKDIR /app
COPY pom.xml .
COPY src ./src
RUN apk add --no-cache git maven && \
    mvn clean package -DskipTests

# Runtime stage
FROM eclipse-temurin:17-jre-alpine
WORKDIR /app

RUN addgroup -S arms && adduser -S arms -G arms && \
    mkdir -p /var/log/arms /app/config && chown -R arms:arms /var/log/arms /app/config
COPY --from=build /app/target/*.jar app.jar
RUN chown arms:arms app.jar

COPY --chown=arms:arms startup.sh /app/startup.sh
RUN chmod 755 startup.sh

EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
    CMD wget -qO- http://localhost:8080/actuator/health/liveness || exit 1

USER arms

# Mount point for Docker Swarm configs (application-prod.yaml, logback-spring.xml)
# Spring Boot picks these up via spring.config.additional-location
ENV SPRING_CONFIG_ADDITIONAL_LOCATION=file:/app/config/

ENTRYPOINT ["/app/startup.sh"]
