# syntax=docker/dockerfile:1

FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /workspace

COPY pom.xml ./
RUN mvn -B -q dependency:go-offline

COPY src ./src
RUN mvn -B -q clean package -DskipTests \
 && mkdir -p /workspace/extracted \
 && java -Djarmode=tools -jar target/balance-api.jar extract --destination /workspace/extracted

FROM eclipse-temurin:21-jdk-alpine AS runtime-build

RUN "$JAVA_HOME/bin/jlink" \
      --add-modules java.base,java.logging,java.naming,java.management,java.instrument,java.sql,java.xml,java.desktop,java.security.jgss,jdk.crypto.ec,jdk.security.auth,jdk.unsupported \
      --strip-debug \
      --no-man-pages \
      --no-header-files \
      --compress=zip-6 \
      --output /javaruntime

FROM alpine:3.21 AS final

RUN addgroup -g 10001 -S balance \
 && adduser  -u 10001 -S balance -G balance -H -s /sbin/nologin \
 && rm -rf /sbin/apk /etc/apk /lib/apk /usr/share/apk /var/cache/apk

ENV JAVA_HOME=/opt/java \
    PATH="/opt/java/bin:${PATH}" \
    LANG=C.UTF-8

COPY --from=runtime-build /javaruntime $JAVA_HOME

WORKDIR /app
COPY --from=build /workspace/extracted/lib             ./lib
COPY --from=build /workspace/extracted/balance-api.jar ./balance-api.jar

RUN chmod -R a-w /app && chmod -R a-w $JAVA_HOME

USER 10001:10001
EXPOSE 8080

ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError -XX:+UseContainerSupport -Djava.io.tmpdir=/tmp -Djava.security.egd=file:/dev/urandom"

HEALTHCHECK --interval=10s --timeout=3s --start-period=90s --retries=6 \
  CMD wget -q -O- http://127.0.0.1:8080/actuator/health/readiness >/dev/null 2>&1 || exit 1

ENTRYPOINT ["java", "-jar", "/app/balance-api.jar"]
