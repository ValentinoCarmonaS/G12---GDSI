# Contrato 01 — Configuración de recursos en tiempo de ejecución por tier (12-Factor)

**Scope**: Parámetros de memoria JVM, compilación JIT, concurrencia HTTP (Tomcat), timeouts de socket, ejecutor asíncrono (`@Async`), pool de base de datos (HikariCP) y caché de sesiones activas en `easyeat/backend/Dockerfile` y `easyeat/backend/src/main/resources/application.yml`.  
**Trazabilidad**: `FR-001`, `FR-002`, `FR-003`, `FR-008`, `FR-009` | `US1`, `US2`, `US5` | `SC-001`, `SC-002`, `SC-003`, `SC-006`.

---

## 1. Valores por defecto (`Tier 1 — 512 MB RAM / 0,1 vCPU`)

Cuando ninguna variable de entorno de dimensionamiento está definida —o cuando la plataforma inyecta una variable vacía (`""`)— el contenedor debe iniciar con el siguiente perfil seguro:

| Categoría | Variable de entorno | Tipo / Unidad | Default (`512 MB`) | Mecanismo de resolución |
|---|---|---|---|---|
| JVM Heap | `JVM_MIN_HEAP` | Memoria JVM (`m`/`g`) | `64m` | `${JVM_MIN_HEAP:-64m}` |
| JVM Heap | `JVM_MAX_HEAP` | Memoria JVM (`m`/`g`) | `176m` | `${JVM_MAX_HEAP:-176m}` |
| JVM Auxiliar | `JVM_MAX_METASPACE` | Memoria JVM (`m`) | `112m` | `${JVM_MAX_METASPACE:-112m}` |
| JVM Auxiliar | `JVM_CODE_CACHE` | Memoria JVM (`m`) | `32m` | `${JVM_CODE_CACHE:-32m}` |
| JVM Auxiliar | `JVM_DIRECT_MEMORY` | Memoria JVM (`m`) | `32m` | `${JVM_DIRECT_MEMORY:-32m}` |
| JVM Auxiliar | `JVM_THREAD_STACK` | Memoria JVM (`k`) | `256k` | `${JVM_THREAD_STACK:-256k}` |
| JVM GC | `JVM_GC_OPTS` | Flags JVM | `-XX:+UseSerialGC` | `${JVM_GC_OPTS:--XX:+UseSerialGC}` |
| JVM Compactación | `JVM_HEAP_FREE_OPTS` | Flags JVM | `-XX:MinHeapFreeRatio=20 -XX:MaxHeapFreeRatio=40` | `${JVM_HEAP_FREE_OPTS:--XX:MinHeapFreeRatio=20 -XX:MaxHeapFreeRatio=40}` |
| JVM JIT | `JVM_TIERED_STOP_AT_LEVEL` | Entero (`1`..`4`) | `1` | `-XX:TieredStopAtLevel=${JVM_TIERED_STOP_AT_LEVEL:-1}` |
| JVM CDS | `JVM_CDS_OPTS` | Flags JVM | `-Xshare:auto -XX:SharedArchiveFile=/app/application.jsa` *(si supera evaluación FR-004; vacío si se descarta)* | `${JVM_CDS_OPTS:-...}` |
| JVM Extensión | `JVM_EXTRA_OPTS` | Flags JVM | *(vacío)* | `${JVM_EXTRA_OPTS:-}` |
| Tomcat Hilos | `SERVER_TOMCAT_THREADS_MAX` | Entero (`≥ 1`) | `20` | `${SERVER_TOMCAT_THREADS_MAX:20}` |
| Tomcat Hilos | `SERVER_TOMCAT_THREADS_MIN_SPARE` | Entero (`≥ 1`) | `4` | `${SERVER_TOMCAT_THREADS_MIN_SPARE:4}` |
| Tomcat Conexiones | `SERVER_TOMCAT_MAX_CONNECTIONS` | Entero (`≥ 1`) | `100` | `${SERVER_TOMCAT_MAX_CONNECTIONS:100}` |
| Tomcat Cola | `SERVER_TOMCAT_ACCEPT_COUNT` | Entero (`≥ 1`) | `50` | `${SERVER_TOMCAT_ACCEPT_COUNT:50}` |
| Tomcat Timeouts | `SERVER_TOMCAT_CONNECTION_TIMEOUT` | Duración (`s`/`ms`) | `15s` | `${SERVER_TOMCAT_CONNECTION_TIMEOUT:15s}` |
| Tomcat Timeouts | `SERVER_TOMCAT_KEEP_ALIVE_TIMEOUT` | Duración (`s`/`ms`) | `30s` | `${SERVER_TOMCAT_KEEP_ALIVE_TIMEOUT:30s}` |
| Shutdown | `SERVER_SHUTDOWN_TIMEOUT` | Duración (`s`) | `20s` | `${SERVER_SHUTDOWN_TIMEOUT:20s}` |
| Async Pool | `SPRING_TASK_EXECUTION_POOL_CORE_SIZE` | Entero (`≥ 1`) | `2` | `${SPRING_TASK_EXECUTION_POOL_CORE_SIZE:2}` |
| Async Pool | `SPRING_TASK_EXECUTION_POOL_MAX_SIZE` | Entero (`≥ core`) | `4` | `${SPRING_TASK_EXECUTION_POOL_MAX_SIZE:4}` |
| Async Cola | `SPRING_TASK_EXECUTION_POOL_QUEUE_CAPACITY` | Entero (`≥ 1`) | `50` | `${SPRING_TASK_EXECUTION_POOL_QUEUE_CAPACITY:50}` |
| Async Shutdown | `SPRING_TASK_EXECUTION_SHUTDOWN_AWAIT_TERMINATION_PERIOD` | Duración (`s`) | `15s` | `${SPRING_TASK_EXECUTION_SHUTDOWN_AWAIT_TERMINATION_PERIOD:15s}` |
| HikariCP Pool | `SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE` | Entero (`≥ 1`) | `5` *(literal YAML)* | Spring Boot relaxed binding |
| HikariCP Pool | `SPRING_DATASOURCE_HIKARI_MINIMUM_IDLE` | Entero (`≥ 1`) | `5` *(literal YAML)* | Spring Boot relaxed binding |
| HikariCP Timeout | `SPRING_DATASOURCE_HIKARI_CONNECTION_TIMEOUT` | Entero (`ms`) | `30000` *(literal YAML)* | Spring Boot relaxed binding |
| HikariCP Validación | `SPRING_DATASOURCE_HIKARI_VALIDATION_TIMEOUT` | Entero (`ms`) | `5000` *(literal YAML)* | Spring Boot relaxed binding |
| Caché Sesiones | `APP_CACHE_USER_SESSION_MAX_SIZE` | Entero largo (`≥ 1`) | `2000` | `${APP_CACHE_USER_SESSION_MAX_SIZE:2000}` |

---

## 2. Mecanismo de sobreescritura por entorno (sin reconstrucción)

1. **Imagen inmutable**: Una única imagen construida en CI/CD sirve para Render Free (`512 MB`) y para instancias pagas (Railway `1–2 GB` o `4+ GB`).
2. **Aislamiento ante valores vacíos**: Las variables JVM usan expansión POSIX `${VAR:-default}`, y el `ENTRYPOINT` ejecuta `unset` sobre las variables de gobernanza de Spring/aplicación (`SERVER_TOMCAT_*`, `SERVER_SHUTDOWN_TIMEOUT`, `SPRING_TASK_EXECUTION_*`, `SPRING_DATASOURCE_HIKARI_*`, `APP_CACHE_*`, `APP_SECURITY_*`) cuando llegan con valor vacío (`""`) antes de invocar `exec java`, evitando fallos de conversión en Spring Boot. Adicionalmente, `UserSessionCache`, `RateLimitingService` y `PasswordResetService` inyectan su parámetro de tope como `String` con parseo defensivo (`null`, en blanco, no numérico o `<= 0` → constante segura por defecto) para preservar la misma garantía fuera de Docker y en pruebas unitarias.
3. **Política de saturación del ejecutor `@Async`**: `spring.task.execution.pool.allow-core-thread-timeout: true` y rechazo explícito ante saturación (`AbortPolicy`, comportamiento estándar de `ThreadPoolTaskExecutor`), evitando crecimiento ilimitado de cola y evitando bloquear hilos HTTP de Tomcat.

---

## 3. Perfiles de referencia para escalado vertical

| Variable | Tier 1: `512 MB` (Render Free, `0,1` vCPU) | Tier 2: `1–2 GB` (Railway inicial, `1–2` vCPU) | Tier 3: `4+ GB` (Railway institucional `~20.000` usuarios / `4` sedes, `4+` vCPU) |
|---|---|---|---|
| `JVM_MIN_HEAP` | `64m` | `256m` | `1024m` |
| `JVM_MAX_HEAP` | `176m` | `768m` (1 GB) / `1024m` (2 GB) | `2048m`–`2560m` |
| `JVM_MAX_METASPACE` | `112m` | `192m` | `256m` |
| `JVM_CODE_CACHE` | `32m` | `128m` | `256m` |
| `JVM_DIRECT_MEMORY` | `32m` | `128m` | `256m` |
| `JVM_THREAD_STACK` | `256k` | `512k` | `512k` |
| `JVM_GC_OPTS` | `-XX:+UseSerialGC` | `-XX:+UseG1GC` | `-XX:+UseG1GC` |
| `JVM_TIERED_STOP_AT_LEVEL` | `1` | `4` | `4` |
| `SERVER_TOMCAT_THREADS_MAX` | `20` | `60` | `150` |
| `SERVER_TOMCAT_THREADS_MIN_SPARE` | `4` | `10` | `20` |
| `SERVER_TOMCAT_MAX_CONNECTIONS` | `100` | `400` | `1000` |
| `SERVER_TOMCAT_ACCEPT_COUNT` | `50` | `100` | `200` |
| `SERVER_TOMCAT_CONNECTION_TIMEOUT` | `15s` | `15s` | `15s` |
| `SERVER_TOMCAT_KEEP_ALIVE_TIMEOUT` | `30s` | `45s` | `60s` |
| `SPRING_TASK_EXECUTION_POOL_CORE_SIZE` | `2` | `4` | `8` |
| `SPRING_TASK_EXECUTION_POOL_MAX_SIZE` | `4` | `8` | `16` |
| `SPRING_TASK_EXECUTION_POOL_QUEUE_CAPACITY` | `50` | `200` | `500` |
| `SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE` | `5` | `15` | `30` |
| `SPRING_DATASOURCE_HIKARI_MINIMUM_IDLE` | `5` | `10` | `15` |
| `APP_CACHE_USER_SESSION_MAX_SIZE` | `2000` | `10000` | `25000` |

### Criterios arquitectónicos para evolución multi-réplica (fuera de implementación en Spec `029`, documentados en `README.md`)

Antes de desplegar `N > 1` réplicas simultáneas del backend:
1. **Invalidación distribuida de sesiones y metadatos**: migrar `UserSessionCache`, `BrandingCache` y `OperatingScheduleCache` (o su señal de invalidación) a un almacenamiento/bus compartido (por ejemplo, Redis) para evitar lecturas obsoletas entre réplicas tras revocaciones de sesión o ediciones de branding/horarios.
2. **Control de tasa y cooldown compartidos**: externalizar los contadores de `RateLimitingService` y `PasswordResetService` a un almacén compartido para que los umbrales de bloqueo (`5` intentos/email, `50` intentos/IP, `60 s` cooldown) se apliquen de forma global y no multiplicados por `N`.
3. **Medios binarios (`BYTEA`)**: evaluar la migración de `dish_photos`, `restaurant_logos` y `user_photos` hacia almacenamiento de objetos (S3/R2) con caché HTTP/CDN cuando el tráfico concurrente de imágenes supere el ancho de banda de PostgreSQL.
4. **Presupuesto de conexiones a PostgreSQL**: garantizar que `N × SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE` no supere el límite `max_connections` del servidor PostgreSQL administrado (o introducir un pooler compatible con migraciones separadas de Flyway).

---

## 4. Invariantes preservados y compatibilidad con Specs `017` y `028`

- **Spec `017` (`NeonDataSourceConfigurationTest`, `NeonDataSourceConfigurationYamlTest`, `ServerPortConfigurationTest`, `FlywayAndCorsConfigurationYamlTest`)**:
  - `server.port` permanece exactamente `${PORT:8080}`.
  - `spring.datasource.url`, `username`, `password` y `driver-class-name` mantienen sus expresiones literales exactas.
  - `spring.datasource.hikari.connection-timeout: 30000`, `validation-timeout: 5000`, `maximum-pool-size: 5` y `minimum-idle: 5` permanecen como **enteros literales** en `application.yml` (sobrescritura 12-Factor delegada al *relaxed binding* de Spring Boot).
  - `spring.flyway.locations` permanece exclusivamente `classpath:db/migration`.
- **Spec `028` (`HttpTransportOptimizationTest`, `UserSessionCacheTest`)**:
  - `server.compression.enabled: true`, `min-response-size: 1024`, `mime-types: application/json,application/problem+json` permanecen intactos.
  - `UserSessionCache.MAX_SIZE = 2000L`, `TTL_MINUTES = 5L` y el constructor `UserSessionCache(UserRepository)` permanecen intactos.
- **No regresión funcional (`FR-008`)**: Cero cambios en rutas REST, esquemas JSON, permisos RBAC, frontend ni migraciones de base de datos.
