FROM --platform=$BUILDPLATFORM maven:3.9.11-eclipse-temurin-25 AS build

WORKDIR /workspace

COPY pom.xml ./
COPY jmqx-app/pom.xml jmqx-app/pom.xml
COPY jmqx-bench/pom.xml jmqx-bench/pom.xml
COPY jmqx-cluster/pom.xml jmqx-cluster/pom.xml
COPY jmqx-common/pom.xml jmqx-common/pom.xml
COPY jmqx-core/pom.xml jmqx-core/pom.xml
COPY jmqx-plugin/pom.xml jmqx-plugin/pom.xml
COPY jmqx-protocol/pom.xml jmqx-protocol/pom.xml
COPY jmqx-rule/pom.xml jmqx-rule/pom.xml
COPY jmqx-spi/pom.xml jmqx-spi/pom.xml
COPY jmqx-transport/pom.xml jmqx-transport/pom.xml

COPY . .

RUN mvn -pl jmqx-app -am -DskipTests package

FROM eclipse-temurin:25-jre

LABEL org.opencontainers.image.title="JMQX" \
      org.opencontainers.image.description="Distributed MQTT 3.1.1 & 5.0 broker built on Java 25 and Netty 4.2" \
      org.opencontainers.image.source="https://github.com/lcwSeven/jmqx" \
      org.opencontainers.image.url="https://lcwseven.github.io/jmqx/" \
      org.opencontainers.image.licenses="Apache-2.0"

WORKDIR /opt/jmqx

COPY --from=build /workspace/jmqx-app/target/jmqx-app.jar /opt/jmqx/jmqx-app.jar

# Runs as the unprivileged user jmqx (uid 1000); all listeners are above 1024. State under
# /opt/jmqx/data belongs to that user, so volumes mounted there need a matching fsGroup (the
# Kubernetes manifests set one). The base image already ships an account with uid/gid 1000 (Ubuntu's
# "ubuntu" user), which is adopted and renamed instead of colliding with it.
RUN set -eu; \
    if getent group 1000 >/dev/null; then \
        current="$(getent group 1000 | cut -d: -f1)"; \
        [ "$current" = "jmqx" ] || groupmod -n jmqx "$current"; \
    else \
        groupadd --gid 1000 jmqx; \
    fi; \
    if getent passwd 1000 >/dev/null; then \
        current="$(getent passwd 1000 | cut -d: -f1)"; \
        [ "$current" = "jmqx" ] || usermod -l jmqx -d /opt/jmqx -s /usr/sbin/nologin "$current"; \
    else \
        useradd --uid 1000 --gid jmqx --home-dir /opt/jmqx --shell /usr/sbin/nologin jmqx; \
    fi; \
    mkdir -p /opt/jmqx/data; \
    chown -R jmqx:jmqx /opt/jmqx

USER jmqx

# The admin console defaults to the loopback interface; inside a container it must bind all
# interfaces for published ports to work, so that is set explicitly here. Change the default
# password before publishing port 18081.
ENV JMQX_JAVA_OPTS="-XX:+UseZGC -XX:+UseCompactObjectHeaders --add-opens=java.base/java.util=ALL-UNNAMED --add-opens=java.base/java.lang=ALL-UNNAMED -Djmqx.admin.panel.host=0.0.0.0"

EXPOSE 1883 8883 8083 8084 7800 7900 17800 18081

VOLUME ["/opt/jmqx/data"]

# Liveness of the admin endpoint (always on, loopback inside the container): a raw HTTP/1.0 request
# through bash's /dev/tcp, so no extra tooling is needed in the runtime image.
HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 CMD \
    ["bash", "-c", "exec 3<>/dev/tcp/127.0.0.1/18081 && printf 'GET /healthz HTTP/1.0\\r\\nHost: localhost\\r\\n\\r\\n' >&3 && head -n 1 <&3 | grep -q ' 200 '"]

ENTRYPOINT ["sh", "-c", "exec java $JMQX_JAVA_OPTS -jar /opt/jmqx/jmqx-app.jar"]
