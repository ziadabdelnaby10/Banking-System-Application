# syntax=docker/dockerfile:1.7
#
# One Dockerfile for every Backend module. Build context is the Backend/ folder.
#
#   docker build -f Backend/Dockerfile --build-arg MODULE=Account --build-arg PORT=9003 Backend
#
# MODULE       folder name of the service (Config, Discovery, Gateway, Identity, Customer, Account,
#              Ledger, Transaction, Approval, Audit, Notification)
# PORT         port the service listens on (see Backend/ports.txt)
# HEALTH_PATH  path used by the container health check (Discovery has no actuator)

# ---- build ----
FROM eclipse-temurin:21-jdk-jammy AS build
ARG MODULE
WORKDIR /workspace

RUN test -n "${MODULE}" || (echo "MODULE build-arg is required" && exit 1)

# Shared libraries are not published anywhere: install them into the build's local Maven repo.
COPY CommonsDTO CommonsDTO
COPY CommonSecurity CommonSecurity
COPY CommonsMessaging CommonsMessaging
COPY CommonsBom CommonsBom
RUN --mount=type=cache,target=/root/.m2 \
    for lib in CommonsDTO CommonSecurity CommonsMessaging; do \
      (cd "$lib" && sed -i 's/\r$//' mvnw && chmod +x mvnw && ./mvnw -B -ntp -q -DskipTests install) || exit 1; \
    done \
    && (cd CommonsDTO && ./mvnw -B -ntp -q -f ../CommonsBom/pom.xml install)

COPY ${MODULE} ${MODULE}
WORKDIR /workspace/${MODULE}
RUN --mount=type=cache,target=/root/.m2 \
    sed -i 's/\r$//' mvnw && chmod +x mvnw && ./mvnw -B -ntp -DskipTests package \
    && mkdir /out && cp target/*.jar /out/app.jar

# ---- runtime ----
FROM eclipse-temurin:21-jre-alpine
ARG PORT=8080
ARG HEALTH_PATH=/actuator/health

RUN addgroup -S app && adduser -S app -G app
WORKDIR /app
COPY --from=build --chown=app:app /out/app.jar app.jar

USER app
ENV SERVER_PORT=${PORT} \
    HEALTH_PATH=${HEALTH_PATH} \
    JAVA_OPTS="-XX:MaxRAMPercentage=75"
EXPOSE ${PORT}

HEALTHCHECK --interval=15s --timeout=3s --start-period=60s --retries=5 \
  CMD wget -q --spider "http://localhost:${SERVER_PORT}${HEALTH_PATH}" || exit 1

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
