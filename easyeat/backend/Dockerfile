# ==============================================================================
# Etapa 1: Build y empaquetado del artefacto Spring Boot con Maven y JDK 21
# ==============================================================================
FROM maven:3.9.9-eclipse-temurin-21-alpine AS builder

WORKDIR /workspace

# Copiar configuración de dependencias y código fuente
COPY pom.xml .
COPY src ./src

# Compilar y empaquetar el JAR ejecutable omitiendo tests y cobertura
RUN mvn clean package -DskipTests -Djacoco.skip=true \
    && java -Djarmode=tools -jar /workspace/target/*.jar extract --destination /workspace/extracted

# ==============================================================================
# Etapa 2: Runtime liviano JRE 21 Alpine con usuario sin privilegios y memoria gobernada
# ==============================================================================
FROM eclipse-temurin:21-jre-alpine

WORKDIR /app

# Crear grupo y usuario no privilegiado 'easyeat' para aislar la ejecución
RUN addgroup -S easyeat && adduser -S easyeat -G easyeat

# Copiar dependencias y artefacto extraídos desde la etapa de compilación (FR-004, D-04)
COPY --from=builder /workspace/extracted/lib/ /app/lib/
COPY --from=builder /workspace/extracted/*.jar /app/app.jar

# Entrenar archivo AppCDS sin conexión JDBC real para optimizar arranque en frío (FR-004, D-04)
RUN java -XX:ArchiveClassesAtExit=/app/application.jsa \
    -Dspring.context.exit=onRefresh \
    -jar /app/app.jar \
    --spring.flyway.enabled=false \
    --spring.jpa.hibernate.ddl-auto=none \
    --spring.datasource.hikari.initialization-fail-timeout=-1 \
    --spring.jpa.database=POSTGRESQL \
    --spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.PostgreSQLDialect \
    --spring.sql.init.mode=never \
    && chown -R easyeat:easyeat /app

# Conmutar la identidad de ejecución a usuario no-root
USER easyeat

# Exponer el puerto por defecto documentado
EXPOSE 8080

# Gobernanza integral de memoria JVM 12-Factor parametrizable con defaults seguros para 512 MB (Spec 029)
ENTRYPOINT ["sh", "-c", "for var in SERVER_TOMCAT_THREADS_MAX SERVER_TOMCAT_THREADS_MIN_SPARE SERVER_TOMCAT_MAX_CONNECTIONS SERVER_TOMCAT_ACCEPT_COUNT SERVER_TOMCAT_CONNECTION_TIMEOUT SERVER_TOMCAT_KEEP_ALIVE_TIMEOUT SERVER_SHUTDOWN_TIMEOUT SPRING_TASK_EXECUTION_POOL_CORE_SIZE SPRING_TASK_EXECUTION_POOL_MAX_SIZE SPRING_TASK_EXECUTION_POOL_QUEUE_CAPACITY SPRING_TASK_EXECUTION_SHUTDOWN_AWAIT_TERMINATION_PERIOD SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE SPRING_DATASOURCE_HIKARI_MINIMUM_IDLE SPRING_DATASOURCE_HIKARI_CONNECTION_TIMEOUT SPRING_DATASOURCE_HIKARI_VALIDATION_TIMEOUT APP_CACHE_USER_SESSION_MAX_SIZE APP_SECURITY_RATE_LIMITING_LOGIN_MAX_EMAIL_ENTRIES APP_SECURITY_RATE_LIMITING_LOGIN_MAX_IP_ENTRIES APP_SECURITY_PASSWORD_RESET_COOLDOWN_MAX_ENTRIES; do eval \"[ -z \\\"\\${$var:-}\\\" ]\" && unset \"$var\"; done; exec java -XX:+UseContainerSupport -XX:+ExitOnOutOfMemoryError ${JVM_GC_OPTS:--XX:+UseSerialGC} -Xms${JVM_MIN_HEAP:-64m} -Xmx${JVM_MAX_HEAP:-176m} -XX:MaxMetaspaceSize=${JVM_MAX_METASPACE:-112m} -XX:ReservedCodeCacheSize=${JVM_CODE_CACHE:-32m} -XX:MaxDirectMemorySize=${JVM_DIRECT_MEMORY:-32m} -Xss${JVM_THREAD_STACK:-256k} -XX:TieredStopAtLevel=${JVM_TIERED_STOP_AT_LEVEL:-1} ${JVM_HEAP_FREE_OPTS:--XX:MinHeapFreeRatio=20 -XX:MaxHeapFreeRatio=40} ${JVM_CDS_OPTS:--Xshare:auto -XX:SharedArchiveFile=/app/application.jsa} ${JVM_EXTRA_OPTS:-} -jar /app/app.jar"]

