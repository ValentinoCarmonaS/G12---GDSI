# Modelo de datos y entidades operativas: eficiencia de recursos y gobernanza 12-Factor

**Feature**: `029-backend-resource-efficiency` | **Fecha**: 28/11/2026 | **Spec**: [spec.md](./spec.md)

Esta especificación no introduce nuevas tablas ni migraciones en PostgreSQL (`FR-008`, `spec.md §Assumptions`). El modelo formaliza las tres entidades operativas clave definidas en `spec.md §Key Entities`, sus campos, orígenes de configuración, reglas de validación, perfiles por tier y trazabilidad frente a requisitos y criterios de éxito.

---

## 1. Perfil de Gobernanza de Recursos en Tiempo de Ejecución

**Propósito**: Representa el conjunto coherente de presupuestos de memoria JVM, nivel de optimización de compilación, concurrencia HTTP, ejecución asíncrona, pool de base de datos y caché de sesiones activas que gobierna el comportamiento del contenedor del backend para un tier de infraestructura determinado sin reconstruir la imagen.

### Campos y valores por defecto (`512 MB` / `0,1` vCPU)

| Dominio | Campo lógico | Variable de entorno | Tipo / Unidad | Default (`512 MB`) | Origen |
|---|---|---|---|---|---|
| Memoria JVM | Heap inicial | `JVM_MIN_HEAP` | String (`<n>m`/`<n>g`) | `64m` | `Dockerfile` (`${VAR:-default}`) |
| Memoria JVM | Heap máximo | `JVM_MAX_HEAP` | String (`<n>m`/`<n>g`) | `176m` | `Dockerfile` (`${VAR:-default}`) |
| Memoria JVM | Metaspace máximo | `JVM_MAX_METASPACE` | String (`<n>m`) | `112m` | `Dockerfile` (`${VAR:-default}`) |
| Memoria JVM | Caché de código JIT | `JVM_CODE_CACHE` | String (`<n>m`) | `32m` | `Dockerfile` (`${VAR:-default}`) |
| Memoria JVM | Memoria directa (off-heap) | `JVM_DIRECT_MEMORY` | String (`<n>m`) | `32m` | `Dockerfile` (`${VAR:-default}`) |
| Memoria JVM | Pila por hilo | `JVM_THREAD_STACK` | String (`<n>k`) | `256k` | `Dockerfile` (`${VAR:-default}`) |
| Memoria JVM | Estrategia GC | `JVM_GC_OPTS` | Flags JVM | `-XX:+UseSerialGC` | `Dockerfile` (`${VAR:-default}`) |
| Memoria JVM | Política de compactación/liberación | `JVM_HEAP_FREE_OPTS` | Flags JVM | `-XX:MinHeapFreeRatio=20 -XX:MaxHeapFreeRatio=40` | `Dockerfile` (`${VAR:-default}`) |
| Compilación | Nivel máximo de compilación JIT | `JVM_TIERED_STOP_AT_LEVEL` | Entero (`1`..`4`) | `1` | `Dockerfile` (`${VAR:-default}`) |
| Arranque | Opciones CDS compartidas | `JVM_CDS_OPTS` | Flags JVM | `-Xshare:auto -XX:SharedArchiveFile=/app/application.jsa` *(sujeto a FR-004)* | `Dockerfile` |
| Extensión | Flags adicionales opcionales | `JVM_EXTRA_OPTS` | Flags JVM | *(vacío)* | `Dockerfile` |
| Concurrencia HTTP | Máximo de hilos de atención | `SERVER_TOMCAT_THREADS_MAX` | Entero (`≥ 1`) | `20` | `application.yml` |
| Concurrencia HTTP | Hilos de reserva mínimos | `SERVER_TOMCAT_THREADS_MIN_SPARE` | Entero (`≥ 1`) | `4` | `application.yml` |
| Concurrencia HTTP | Conexiones concurrentes máximas | `SERVER_TOMCAT_MAX_CONNECTIONS` | Entero (`≥ 1`) | `100` | `application.yml` |
| Concurrencia HTTP | Cola de espera entrante | `SERVER_TOMCAT_ACCEPT_COUNT` | Entero (`≥ 1`) | `50` | `application.yml` |
| Timeouts HTTP | Tiempo máximo de espera de conexión | `SERVER_TOMCAT_CONNECTION_TIMEOUT` | Duración (`Duration`) | `15s` | `application.yml` |
| Timeouts HTTP | Persistencia `keep-alive` | `SERVER_TOMCAT_KEEP_ALIVE_TIMEOUT` | Duración (`Duration`) | `30s` | `application.yml` |
| Apagado ordenado | Ventana de drenaje HTTP/ciclo de vida | `SERVER_SHUTDOWN_TIMEOUT` | Duración (`Duration`) | `20s` | `application.yml` |
| Ejecutor `@Async` | Hilos base del pool | `SPRING_TASK_EXECUTION_POOL_CORE_SIZE` | Entero (`≥ 1`) | `2` | `application.yml` |
| Ejecutor `@Async` | Hilos máximos del pool | `SPRING_TASK_EXECUTION_POOL_MAX_SIZE` | Entero (`≥ core`) | `4` | `application.yml` |
| Ejecutor `@Async` | Capacidad máxima de cola | `SPRING_TASK_EXECUTION_POOL_QUEUE_CAPACITY` | Entero (`≥ 1`) | `50` | `application.yml` |
| Ejecutor `@Async` | Ventana de terminación de tareas | `SPRING_TASK_EXECUTION_SHUTDOWN_AWAIT_TERMINATION_PERIOD` | Duración (`Duration`) | `15s` | `application.yml` |
| Pool BD (HikariCP) | Tamaño máximo del pool | `SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE` | Entero (`≥ 1`) | `5` *(literal YAML)* | Spring relaxed binding |
| Pool BD (HikariCP) | Conexiones ociosas mínimas | `SPRING_DATASOURCE_HIKARI_MINIMUM_IDLE` | Entero (`≥ 1`) | `5` *(literal YAML)* | Spring relaxed binding |
| Pool BD (HikariCP) | Espera máxima de conexión JDBC | `SPRING_DATASOURCE_HIKARI_CONNECTION_TIMEOUT` | Entero (`ms`) | `30000` *(literal YAML)* | Spring relaxed binding |
| Pool BD (HikariCP) | Espera máxima de validación JDBC | `SPRING_DATASOURCE_HIKARI_VALIDATION_TIMEOUT` | Entero (`ms`) | `5000` *(literal YAML)* | Spring relaxed binding |
| Caché de sesiones | Límite máximo de usuarios cacheados | `APP_CACHE_USER_SESSION_MAX_SIZE` | Entero largo (`≥ 1`) | `2000` | `application.yml` / `UserSessionCache` |

### Tiers de referencia documentados

| Parámetro | Tier 1 — Capa gratuita (`512 MB` / `0,1` vCPU, default) | Tier 2 — Pago inicial (`1–2 GB` / `1–2` vCPU) | Tier 3 — Institucional (`4+ GB` / `4+` vCPU, `~20.000` usuarios / `4` sedes) |
|---|---|---|---|
| `JVM_MIN_HEAP` / `JVM_MAX_HEAP` | `64m` / `176m` | `256m` / `768m`–`1024m` | `1024m` / `2048m`–`2560m` |
| `JVM_MAX_METASPACE` | `112m` | `192m` | `256m` |
| `JVM_CODE_CACHE` | `32m` | `128m` | `256m` |
| `JVM_DIRECT_MEMORY` | `32m` | `128m` | `256m` |
| `JVM_THREAD_STACK` | `256k` | `512k` | `512k` |
| `JVM_GC_OPTS` | `-XX:+UseSerialGC` | `-XX:+UseG1GC` | `-XX:+UseG1GC` |
| `JVM_TIERED_STOP_AT_LEVEL` | `1` | `4` | `4` |
| `SERVER_TOMCAT_THREADS_MAX` / `MIN_SPARE` | `20` / `4` | `60` / `10` | `150` / `20` |
| `SERVER_TOMCAT_MAX_CONNECTIONS` / `ACCEPT_COUNT` | `100` / `50` | `400` / `100` | `1000` / `200` |
| `SERVER_TOMCAT_CONNECTION_TIMEOUT` / `KEEP_ALIVE_TIMEOUT` | `15s` / `30s` | `15s` / `45s` | `15s` / `60s` |
| `SPRING_TASK_EXECUTION_POOL_*` (`core`/`max`/`queue`) | `2` / `4` / `50` | `4` / `8` / `200` | `8` / `16` / `500` |
| `SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE` / `MINIMUM_IDLE` | `5` / `5` | `15` / `10` | `30` / `15` |
| `APP_CACHE_USER_SESSION_MAX_SIZE` | `2000` | `10000` | `25000` |

### Reglas de validación

1. **Resiliencia ante variables ausentes o vacías**: Toda variable no definida o igual a cadena vacía (`""`) debe resolver al default seguro del Tier 1 (`512 MB`) mediante `${VAR:-default}` (JVM), `unset` de variables vacías de Spring/aplicación en el `ENTRYPOINT` antes de `exec java` y parseo defensivo vía `String` en las cachés configurables; nunca debe dejar la JVM sin techo de memoria ni abortar el arranque por valor ausente o vacío (**Edge Case 2**).
2. **Coherencia de presupuesto en `512 MB`**: La suma de `JVM_MAX_HEAP` (`176 MB`) + `JVM_MAX_METASPACE` (`112 MB`) + `JVM_CODE_CACHE` (`32 MB`) + `JVM_DIRECT_MEMORY` (`32 MB`) + pilas (`20 × 256 KB ≈ 5 MB`) opera dentro del límite físico considerando el compromiso real de metaspace/heap en reposo (`≤ 290 MB`) y bajo pico (`≤ 430 MB`), reservando `≥ 80 MB` de margen para kernel, bibliotecas nativas y conexiones TLS (**SC-002**).
3. **Coherencia de apagado**: `SPRING_TASK_EXECUTION_SHUTDOWN_AWAIT_TERMINATION_PERIOD` (`15s`) debe mantenerse menor que `SERVER_SHUTDOWN_TIMEOUT` (`20s`) para no exceder la ventana total de drenaje (**FR-005**, **SC-004**).
4. **Coherencia de límites de caché**: Si `APP_CACHE_USER_SESSION_MAX_SIZE` llega vacía, en blanco, no numérica o `<= 0`, `UserSessionCache` aplica su constante segura `MAX_SIZE = 2000L`.
5. **Preservación de literales YAML**: `spring.datasource.hikari.*` permanece con enteros literales en `application.yml` para no romper `NeonDataSourceConfigurationTest` ni `NeonDataSourceConfigurationYamlTest` (**FR-008**).

### Trazabilidad

- **Requisitos**: `FR-001`, `FR-002`, `FR-003`, `FR-005`, `FR-008`, `FR-009`
- **Historias y criterios**: `US1`, `US2`, `US3`, `US5` | `SC-001`, `SC-002`, `SC-003`, `SC-004`, `SC-006`

---

## 2. Entrada de Control de Tasa Acotada y Cachés en Memoria con Purga Proactiva

**Propósito**: Modela las entradas temporales en memoria expuestas a tráfico externo sin autenticar (control de tasa de login por correo, control de tasa de login por IP y enfriamiento de recuperación de contraseña) junto con la política transversal de purga proactiva aplicable a todas las cachés Caffeine del backend.

### Campos por estructura de control de tasa / enfriamiento

| Estructura propietaria | Clave (`identificador`) | Tipo de clave | Valor almacenado | Tope por defecto | Variable de entorno de tope | TTL (`expireAfterWrite`) | Umbral funcional |
|---|---|---|---|---|---|---|---|
| `RateLimitingService.emailAttempts` | Correo normalizado (`trim().toLowerCase()`) | `CORREO` | `AtomicInteger` (contador de fallos) | `10.000` | `APP_SECURITY_RATE_LIMITING_LOGIN_MAX_EMAIL_ENTRIES` | `15 min` | `5` intentos (`MAX_EMAIL_ATTEMPTS`) |
| `RateLimitingService.ipAttempts` | Dirección IP normalizada (`trim()`) | `IP` | `AtomicInteger` (contador de fallos) | `10.000` | `APP_SECURITY_RATE_LIMITING_LOGIN_MAX_IP_ENTRIES` | `1 hora` | `50` intentos (`MAX_IP_ATTEMPTS`) |
| `PasswordResetService.emailCooldownCache` | Correo normalizado (`trim().toLowerCase()`) | `CORREO` | `Instant` (marca de última solicitud) | `10.000` | `APP_SECURITY_PASSWORD_RESET_COOLDOWN_MAX_ENTRIES` | `60 s` | `1` solicitud cada `60 s` |

### Inventario transversal de purga proactiva (7 cachés Caffeine del backend)

| Caché | Clase propietaria | Tope máximo | TTL | Purga proactiva | Invalidación adicional |
|---|---|---|---|---|---|
| Intentos de login por correo | `RateLimitingService` | `10.000` (env) | `15 min` | `Scheduler.systemScheduler()` | `resetLoginAttempts` / `clear` |
| Intentos de login por IP | `RateLimitingService` | `10.000` (env) | `1 hora` | `Scheduler.systemScheduler()` | `clear` |
| Cooldown recuperación contraseña | `PasswordResetService` | `10.000` (env) | `60 s` | `Scheduler.systemScheduler()` | `clearCooldowns` |
| Sesiones de usuario activas | `UserSessionCache` | `2.000` (env) | `5 min` | `Scheduler.systemScheduler()` | Evict sincrónico + `@EntityListeners` (Spec `028`) |
| Identidad visual (`DINER`/`ADMIN`) | `BrandingCache` | `200` | `15 min` | `Scheduler.systemScheduler()` | Evict sincrónico + `@EntityListeners` (Spec `028`) |
| Horarios semanales por local | `OperatingScheduleCache` | `200` | `15 min` | `Scheduler.systemScheduler()` | Evict sincrónico + `@EntityListeners` (Spec `028`) |
| Taxonomía dietaria | `DietaryTaxonomyCache` | `1` | `60 min` | `Scheduler.systemScheduler()` | `evictAll` (Spec `028`) |

### Reglas de validación y ciclo de vida de estados

1. **Acotamiento estricto de cardinalidad**: Bajo saturación (ej. `50 000` correos o IPs distintos en `SC-005`), tras mantenimiento de Caffeine (`cleanUp()`), el tamaño estimado retenido permanece `≤ maximumSize` (`10.000` por defecto), ocupando `< 2 MB` en heap para las estructuras de login.
2. **Política de eviction ante saturación**: Caffeine aplica W-TinyLFU, priorizando retener identificadores con accesos frecuentes recientes (atacantes activos repetidos) y desalojando claves antiguas o de un solo intento (**Edge Case 3**).
3. **Purga proactiva por TTL**: Las entradas vencidas se eliminan proactivamente por el planificador compartido del sistema (`Scheduler.systemScheduler()`) al expirar su ventana temporal, sin requerir tráfico posterior para liberar memoria (**FR-006**, **SC-005**).
4. **Guarda de valor mínimo**: Cualquier parámetro de tamaño máximo `<= 0` revierte de forma segura al valor por defecto (`10.000` para seguridad; `2.000` para sesiones).
5. **Transiciones de estado de una entrada**:
   - `Ausente` → `Activa` (al registrar primer intento fallido o solicitud de recuperación).
   - `Activa` → `Bloqueada` (cuando `contador >= MAX_EMAIL_ATTEMPTS` o `MAX_IP_ATTEMPTS`, o mientras existe en `emailCooldownCache`).
   - `Activa / Bloqueada` → `Purgada` (por expiración proactiva de TTL, desalojo W-TinyLFU al alcanzar el techo, o reinicio explícito tras login exitoso en `emailAttempts`).

### Trazabilidad

- **Requisitos**: `FR-003`, `FR-006`, `FR-008`
- **Historias y criterios**: `US4` | `SC-003`, `SC-005`, `SC-006`

---

## 3. Contrato de Imagen Embalada

**Propósito**: Especifica las propiedades estructurales, de seguridad, empaquetado y ciclo de vida que toda imagen Docker desplegable del backend (`easyeat/backend/Dockerfile`) debe cumplir y que son verificables automáticamente por pruebas estáticas y de contenedor.

### Propiedades verificables

| Propiedad | Especificación verificable | Origen contractual | Mecanismo de verificación |
|---|---|---|---|
| Base de compilación | `maven:3.9.9-eclipse-temurin-21-alpine` | Spec `017` preservado (`FR-008`) | `BackendDockerfileContractTest`, `verify-backend-image.sh` |
| Base de ejecución | `eclipse-temurin:21-jre-alpine` | Spec `017` preservado (`FR-008`) | `BackendDockerfileContractTest`, `verify-backend-image.sh` |
| Usuario sin privilegios | Grupo y usuario `easyeat` (`USER easyeat`, `UID != 0`) | Spec `017` preservado (`FR-008`) | `BackendDockerfileContractTest`, `verify-backend-image.sh` (`whoami`) |
| Ausencia de fuente y toolchain | `0` archivos `.java`, ausencia de `mvn` y `.m2`, exclusiones en `.dockerignore` | Spec `017` preservado (`FR-008`) | `BackendDockerignoreTest`, `verify-backend-image.sh` |
| Preparación en fase de build | Layout extraído `jarmode=tools extract` (`/app/app.jar` + `/app/lib/*.jar`) y opcionalmente `/app/application.jsa` (solo si aporta ganancia medida) | Spec `029` (`FR-004`) | `BackendDockerfileContractTest`, medición empírica `SC-004` |
| Gobernanza parametrizable de memoria | `-XX:+UseContainerSupport`, presupuestos acotados por defecto para `512 MB` (`SerialGC`, `Xmx176m`, `MaxMetaspaceSize=112m`, `ReservedCodeCacheSize=32m`, `MaxDirectMemorySize=32m`, `Xss256k`, `TieredStopAtLevel=1`), **ausencia** de `-XX:MaxRAMPercentage=75.0`, sobreescribible por env sin reconstruir | Spec `029` enmienda `017` (`FR-001`, `FR-003`, `FR-009`) | `BackendDockerfileContractTest`, `verify-backend-image.sh` |
| Propagación de señales | `exec java` como proceso principal (`PID 1`) para recibir `SIGTERM` directamente | Spec `029` (`FR-005`) | `BackendDockerfileContractTest`, prueba de `SIGTERM` en `quickstart.md` |
| Sondas y superficie pública | `/actuator/health`, `/actuator/health/liveness`, `/actuator/health/readiness` públicos sin detalles internos ni métricas públicas | Spec `017` + Spec `029` (`FR-005`, `FR-008`) | `ActuatorHealthEndpointConfigurationYamlTest`, `ActuatorHealthEndpointIntegrationTest` |
| Higiene productiva | Cero `UserDetailsServiceAutoConfiguration` / contraseñas generadas, `jmx=false`, `application.admin=false`, `format_sql=false` | Spec `029` (`FR-007`) | Pruebas de contexto/configuración y revisión de logs (`SC-005`) |

### Trazabilidad

- **Requisitos**: `FR-001`, `FR-004`, `FR-005`, `FR-007`, `FR-008`, `FR-009`
- **Historias y criterios**: `US1`, `US2`, `US3`, `US4`, `US5` | `SC-001`, `SC-002`, `SC-003`, `SC-004`, `SC-005`, `SC-006`
