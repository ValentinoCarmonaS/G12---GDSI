---
description: "Lista de tareas atómicas ordenadas por dependencia con enfoque TDD (RED -> GREEN) para la Spec 029"
---

# Tareas: eficiencia de recursos, gobernanza de memoria y escalabilidad 12-Factor del backend (Spec 029)

**Input**: Documentos de diseño en `specs/029-backend-resource-efficiency/` (`spec.md`, `plan.md`, `research.md`, `data-model.md`, `contracts/01`–`04`, `quickstart.md`) y `.specify/memory/constitution.md` (v2.1.1).

**Prerequisites**: `plan.md` (completo), `spec.md` (`Status: Approved`, autorización explícita single-tier Principio X del 28/11/2026 y autorización explícita de rama única `029-backend-resource-efficiency` con commits atómicos por historia/fase en `plan.md §Complexity Tracking`), `research.md` (`D-01`–`D-09`), `data-model.md`, `contracts/01`–`04`, `quickstart.md`.

**Tests (TDD obligatorio — alcance exclusivo backend y empaquetado)**: Todas las historias siguen disciplina estricta **RED primero → GREEN después** exclusivamente sobre backend, configuración y contratos de empaquetado Docker (`FR-008`, decisión `Tasks Q1` del 28/11/2026: cero tareas de frontend). `BackendDockerfileContractTest.java` evoluciona incrementalmente en TDD a través de `US1`, `US2`, `US3` y `US5` para mantener `mvn test` 100 % en verde al finalizar cada historia (decisión `Tasks Q2`).

**Organization**: Tareas agrupadas por User Story (`US1`–`US5` en orden de prioridad `P1` → `P2`) para entregar incrementos atómicos e independientemente verificables.

## Formato: `- [ ] [ID] [P?] [Story?] Descripción con ruta exacta`

- **[P]**: Ejecutable en paralelo (archivos distintos, sin dependencia sobre tareas incompletas).
- **[Story]**: Etiqueta de historia de usuario (`[US1]` a `[US5]`) únicamente en las fases de historias; omitida en Setup, Foundational y Polish.
- Cada tarea referencia sus requisitos y decisiones origen (`FR-xxx`, `SC-xxx`, `D-xx`) y rutas exactas relativas a la raíz del repositorio.

---

## Phase 1: Setup (línea base y verificación de alcance)

**GitHub Issue**: [#535](https://github.com/ValentinoCarmonaS/G12---GDSI/issues/535)

**Purpose**: Confirmar línea base limpia sin dependencias nuevas ni cambios fuera de alcance y medir el tiempo de arranque en frío actual como referencia para la compuerta de `FR-004` / `SC-004`.

- [X] T001 Verificar línea base de pruebas contractuales heredadas (`mvn test -Dtest=BackendDockerfileContractTest,BackendDockerignoreTest,NeonDataSourceConfigurationTest,NeonDataSourceConfigurationYamlTest,ActuatorHealthEndpointConfigurationYamlTest,ActuatorHealthEndpointIntegrationTest,HttpTransportOptimizationTest` en `easyeat/backend/`), ausencia de nuevas dependencias en `easyeat/backend/pom.xml` e inmutabilidad de `easyeat/frontend/` y `easyeat/backend/src/main/resources/db/migration/` (`FR-008`, `D-08`)
- [X] T002 Construir la imagen Docker de línea base desde `easyeat/backend/Dockerfile` y registrar el tiempo de arranque en frío bajo restricción `--cpus=0.1 --memory=512m --memory-swap=512m` como referencia empírica frente a `205–226 s` para la compuerta de `FR-004` / `SC-004` (`D-04`, `quickstart.md §3 US3`)

---

## Phase 2: Foundational (red de seguridad de invariantes heredados)

**GitHub Issue**: [#536](https://github.com/ValentinoCarmonaS/G12---GDSI/issues/536)

**Purpose**: Establecer la suite base de verificación de gobernanza de recursos preservando los contratos de Specs `017` y `028` antes de modificar `easyeat/backend/src/main/resources/application.yml` o `easyeat/backend/Dockerfile`.

**CRITICO**: Ninguna historia de usuario comienza hasta completar el checkpoint de esta fase.

- [X] T003 Crear `easyeat/backend/src/test/java/com/easyeat/config/BackendResourceGovernanceConfigurationTest.java` verificando los invariantes compartidos heredados de `017` y `028` en `easyeat/backend/src/main/resources/application.yml` (`server.port=${PORT:8080}`, enteros literales `spring.datasource.hikari.*` `5`/`5`/`30000`/`5000`, `server.compression.*` GZIP `≥ 1024 B`, `management.endpoints.web.exposure.include=health` y `show-details=when-authorized`) (`FR-008`, `D-03`, `D-08`, `contracts/01 §4`, `contracts/04 §4`)
- [X] T004 Ejecutar verificación GREEN del checkpoint fundacional (`mvn test -Dtest=BackendResourceGovernanceConfigurationTest,NeonDataSourceConfigurationTest,NeonDataSourceConfigurationYamlTest,ActuatorHealthEndpointConfigurationYamlTest,BackendDockerignoreTest` en `easyeat/backend/`) (`FR-008`, `SC-006`)

**Checkpoint**: Línea base verificada y red de seguridad sobre invariantes de `017`/`028` en verde; la implementación por historia de usuario puede comenzar.

---

## Phase 3: User Story 1 — Operación continua y sin reinicios por memoria en entornos de 512 MB (Priority: P1) [MVP]

**GitHub Issue**: [#537](https://github.com/ValentinoCarmonaS/G12---GDSI/issues/537)

**Goal**: Reemplazar el techo obsoleto del `75 %` de memoria dinámica por una gobernanza integral coordinada para `512 MB` (`SerialGC`, `Xms64m`/`Xmx176m`, `MaxMetaspaceSize=112m`, `ReservedCodeCacheSize=32m`, `MaxDirectMemorySize=32m`, `Xss256k`, `TieredStopAtLevel=1`, `HeapFreeRatio`) y acotar la concurrencia HTTP de Tomcat (`20`/`4`/`100`/`50`, `15s`/`30s`) junto con el ejecutor `@Async` (`2`/`4`/`50`, `AbortPolicy`), garantizando reposo `≤ 290 MB` y resistencia sin OOM ante ráfagas de `40` concurrentes con fotografías de `5 MB`.

**Independent Test**: Ejecutar `BackendDockerfileContractTest` y `BackendResourceGovernanceConfigurationTest` en verde y desplegar la imagen con defaults bajo `--memory=512m --memory-swap=512m --cpus=0.1`, comprobando reposo `≤ 290 MB`, pico `≤ 430 MB` y `0` reinicios ante ráfagas concurrentes (`SC-001`, `SC-002`).

### Tests para User Story 1 (TDD — RED primero)

> **NOTA: Escribir y ejecutar estas pruebas PRIMERO, confirmando que FALLAN (RED) antes de implementar el código productivo.**

- [X] T005 [P] [US1] Actualizar `easyeat/backend/src/test/java/com/easyeat/config/BackendDockerfileContractTest.java` (RED) exigiendo ausencia de `-XX:MaxRAMPercentage=75.0` y presencia de `-XX:+UseContainerSupport`, `-XX:+ExitOnOutOfMemoryError`, `-XX:+UseSerialGC`, `64m`/`176m`/`112m`/`32m`/`32m`/`256k`, `TieredStopAtLevel` default `1` y `MinHeapFreeRatio=20`/`MaxHeapFreeRatio=40` (verificando valores compatibles con su posterior parametrización en `T011`), preservando las bases Alpine y `USER easyeat` (`FR-001`, `FR-008`, `D-01`, `contracts/02`, Tasks Q2)
- [X] T006 [P] [US1] Agregar pruebas RED en `easyeat/backend/src/test/java/com/easyeat/config/BackendResourceGovernanceConfigurationTest.java` validando los defaults acotados de Tomcat (`threads.max=20`, `threads.min-spare=4`, `max-connections=100`, `accept-count=50`, `connection-timeout=15s`, `keep-alive-timeout=30s`) y del ejecutor `@Async` (`core-size=2`, `max-size=4`, `queue-capacity=50`, `allow-core-thread-timeout=true`, rechazo explícito con `TaskRejectedException` al exceder la cola) (`FR-002`, `SC-005`, `D-02`, `contracts/01`, Edge Case 1, Edge Case 6)
- [X] T007 [US1] Ejecutar `mvn test -Dtest=BackendDockerfileContractTest,BackendResourceGovernanceConfigurationTest` en `easyeat/backend/` y confirmar fallo esperado (RED) previo a la implementación de `US1`

### Implementación para User Story 1 (TDD — GREEN)

- [X] T008 [P] [US1] Actualizar `easyeat/backend/Dockerfile` reemplazando `-XX:MaxRAMPercentage=75.0` por el perfil por defecto acotado de `512 MB` (`-XX:+UseContainerSupport`, `-XX:+ExitOnOutOfMemoryError`, `-XX:+UseSerialGC`, `-Xms64m`, `-Xmx176m`, `-XX:MaxMetaspaceSize=112m`, `-XX:ReservedCodeCacheSize=32m`, `-XX:MaxDirectMemorySize=32m`, `-Xss256k`, `-XX:TieredStopAtLevel=1`, `-XX:MinHeapFreeRatio=20`, `-XX:MaxHeapFreeRatio=40`) conservando etapas `maven:3.9.9-eclipse-temurin-21-alpine` → `eclipse-temurin:21-jre-alpine` y `USER easyeat` (`FR-001`, `FR-008`, `D-01`, `contracts/01`, `contracts/02`)
- [X] T009 [P] [US1] Configurar en `easyeat/backend/src/main/resources/application.yml` los límites acotados por defecto de Tomcat (`server.tomcat.threads.max: 20`, `min-spare: 4`, `max-connections: 100`, `accept-count: 50`, `connection-timeout: 15s`, `keep-alive-timeout: 30s`) y del ejecutor asíncrono (`spring.task.execution.pool.core-size: 2`, `max-size: 4`, `queue-capacity: 50`, `allow-core-thread-timeout: true`), preservando los enteros literales de `spring.datasource.hikari.*` y `server.compression.*` (`FR-002`, `FR-008`, `D-02`, `contracts/01`)
- [X] T010 [US1] Ejecutar verificación GREEN del MVP (`mvn test -Dtest=BackendDockerfileContractTest,BackendResourceGovernanceConfigurationTest,NeonDataSourceConfigurationTest,NeonDataSourceConfigurationYamlTest,HttpTransportOptimizationTest` en `easyeat/backend/`) confirmando paso de RED a GREEN (`FR-001`, `FR-002`, `FR-008`, `SC-006`)

**Checkpoint**: User Story 1 (MVP) implementada y verificada en verde; el presupuesto `512 MB`, los límites de Tomcat/timeouts y la cola acotada `@Async` operan sin romper `017` ni `028`.

---

## Phase 4: User Story 2 — Escalabilidad 12-Factor sin cambios de código ni reconstrucción de imagen (Priority: P1)

**GitHub Issue**: [#538](https://github.com/ValentinoCarmonaS/G12---GDSI/issues/538)

**Goal**: Hacer que el `100 %` de los parámetros de memoria JVM, compilación JIT (`1` → `4`), concurrencia Tomcat, ejecutor `@Async`, pool HikariCP y caché de sesiones (`UserSessionCache`, default `2.000` → `10.000+`) sean sobreescribibles mediante variables de entorno sobre la misma imagen compilada, con fallback seguro ante variables ausentes o vacías (`""`).

**Independent Test**: Verificar mediante pruebas automatizadas de resolución de propiedades/caché y ejecutando la misma imagen Docker dos veces (sin variables / con variables vacías vs perfil Tier 2/3) que todos los límites efectivos se adaptan sin reconstruir la imagen (`SC-003`).

### Tests para User Story 2 (TDD — RED primero)

> **NOTA: Escribir y ejecutar estas pruebas PRIMERO, confirmando que FALLAN (RED) antes de implementar el código productivo.**

- [X] T011 [P] [US2] Ampliar `easyeat/backend/src/test/java/com/easyeat/config/BackendDockerfileContractTest.java` (RED) actualizando las aserciones de `T005` a forma parametrizada con `ENTRYPOINT ["sh", "-c", "... exec java ..."]`, expansión POSIX `${VAR:-default}` resiliente a variables vacías para `JVM_MIN_HEAP`, `JVM_MAX_HEAP`, `JVM_MAX_METASPACE`, `JVM_CODE_CACHE`, `JVM_DIRECT_MEMORY`, `JVM_THREAD_STACK`, `JVM_GC_OPTS`, `JVM_HEAP_FREE_OPTS`, `JVM_TIERED_STOP_AT_LEVEL` y `JVM_EXTRA_OPTS`, y sanitización (`unset`) de variables vacías de Spring/aplicación antes de `exec java` (`FR-003`, `FR-005`, `SC-003`, `D-01`, `contracts/01`, `contracts/02`, Edge Case 2)
- [X] T012 [P] [US2] Ampliar `easyeat/backend/src/test/java/com/easyeat/config/BackendResourceGovernanceConfigurationTest.java` (RED) validando sobreescritura por variables de entorno de Tomcat (`SERVER_TOMCAT_THREADS_*`, `MAX_CONNECTIONS`, `ACCEPT_COUNT`, `CONNECTION_TIMEOUT`, `KEEP_ALIVE_TIMEOUT`), `@Async` (`SPRING_TASK_EXECUTION_POOL_*`), HikariCP vía *relaxed binding* (`SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE=15`, `MINIMUM_IDLE=10`, `CONNECTION_TIMEOUT=45000`, `VALIDATION_TIMEOUT=8000`) y caché de sesiones (`APP_CACHE_USER_SESSION_MAX_SIZE=10000` y fallback ante `""`), más preservación de defaults cuando las variables no se proveen (`FR-003`, `SC-003`, `D-03`, `contracts/01`, Edge Case 2)
- [X] T013 [P] [US2] Ampliar `easyeat/backend/src/test/java/com/easyeat/auth/cache/UserSessionCacheTest.java` (RED) verificando inyección configurable vía `String` de `maxSize` (ej. `"10000"` y techo acotado en test), guarda defensiva ante `null`, `""`, no numérico o `<= 0` → `2000`, y preservación de `MAX_SIZE = 2000L`, `TTL_MINUTES = 5L` y constructor `UserSessionCache(UserRepository)` (`FR-003`, `FR-008`, `D-06`, `contracts/03`, Edge Case 2)
- [X] T014 [US2] Ejecutar `mvn test -Dtest=BackendDockerfileContractTest,BackendResourceGovernanceConfigurationTest,UserSessionCacheTest` en `easyeat/backend/` y confirmar fallo esperado (RED)

### Implementación para User Story 2 (TDD — GREEN)

- [X] T015 [P] [US2] Parametrizar las opciones JVM en `easyeat/backend/Dockerfile` adoptando `ENTRYPOINT ["sh", "-c", "... exec java ..."]` con sanitización (`unset`) de variables de gobernanza vacías de Spring/aplicación antes de `exec java` y expansión POSIX `${VAR:-default}` para `JVM_MIN_HEAP`, `JVM_MAX_HEAP`, `JVM_MAX_METASPACE`, `JVM_CODE_CACHE`, `JVM_DIRECT_MEMORY`, `JVM_THREAD_STACK`, `JVM_GC_OPTS`, `JVM_HEAP_FREE_OPTS`, `JVM_TIERED_STOP_AT_LEVEL` y `JVM_EXTRA_OPTS` (`FR-003`, `FR-005`, `SC-003`, `D-01`, `contracts/01`, Edge Case 2)
- [X] T016 [P] [US2] Parametrizar en `easyeat/backend/src/main/resources/application.yml` las propiedades de Tomcat (`${SERVER_TOMCAT_*:...}`), ejecutor `@Async` (`${SPRING_TASK_EXECUTION_POOL_*:...}`) y `app.cache.user-session.max-size: ${APP_CACHE_USER_SESSION_MAX_SIZE:2000}`, manteniendo los enteros literales de `spring.datasource.hikari.*` para *relaxed binding* (`FR-003`, `FR-008`, `D-03`, `contracts/01`)
- [X] T017 [P] [US2] Actualizar `easyeat/backend/src/main/java/com/easyeat/auth/cache/UserSessionCache.java` para aceptar `@Value("${app.cache.user-session.max-size:2000}") String maxSize` vía constructor `@Autowired` con parseo defensivo (`null`, en blanco `""`, no numérico o `<= 0` → `MAX_SIZE`), conservando el constructor público `UserSessionCache(UserRepository)` y las constantes `MAX_SIZE` y `TTL_MINUTES` (`FR-003`, `FR-008`, `D-06`, `contracts/03`, Edge Case 2)
- [X] T018 [P] [US2] Actualizar `easyeat/backend/.env.example` documentando las variables opcionales de dimensionamiento JVM, Tomcat, `@Async`, HikariCP y caché de sesiones con sus valores por defecto seguros para `512 MB` (sujeto a sincronización final post-`T028` en `T042`) (`FR-003`, `FR-009`, `D-09`, `contracts/01`)
- [X] T019 [US2] Ejecutar verificación GREEN de US2 (`mvn test -Dtest=BackendDockerfileContractTest,BackendResourceGovernanceConfigurationTest,UserSessionCacheTest,NeonDataSourceConfigurationTest,NeonDataSourceConfigurationYamlTest` en `easyeat/backend/`) confirmando paso de RED a GREEN (`SC-003`, `SC-006`)

**Checkpoint**: User Stories 1 y 2 completas y verificables en verde; la misma imagen opera con defaults seguros en `512 MB` y escala verticalmente por variables de entorno sin reconstruirse.

---

## Phase 5: User Story 3 — Arranque en frío optimizado y apagado ordenado (Priority: P2)

**GitHub Issue**: [#539](https://github.com/ValentinoCarmonaS/G12---GDSI/issues/539)

**Goal**: Optimizar el arranque en frío en fase de construcción (`jarmode=tools extract` + evaluación empírica de AppCDS con `-Xshare:auto`), garantizar entrega directa de `SIGTERM` a `java` (`PID 1` vía `exec java`), exponer sondas `/actuator/health/liveness` y `/actuator/health/readiness` sin abrir métricas internas públicas, y completar apagado ordenado (`20 s` por defecto) con drenaje HTTP/async y cierre limpio de HikariCP.

**Independent Test**: Verificar en pruebas automatizadas `/actuator/health/liveness`, `/actuator/health/readiness`, bloqueo de `/actuator/metrics` y propiedades de `graceful shutdown`; luego medir en Docker (`0,1` vCPU / `512 MB`) la reducción del arranque en frío (`≥ 20 %` o `≥ 35 %` con AppCDS) y la salida limpia ante `SIGTERM` en `< 20 s` (`SC-004`).

### Tests para User Story 3 (TDD — RED primero)

> **NOTA: Escribir y ejecutar estas pruebas PRIMERO, confirmando que FALLAN (RED) antes de implementar el código productivo.**

- [ ] T020 [P] [US3] Ampliar `easyeat/backend/src/test/java/com/easyeat/config/BackendDockerfileContractTest.java` (RED) exigiendo preparación en fase de construcción (`-Djarmode=tools`, `extract`, copia separada de `/app/lib/` y `/app/app.jar`) y manteniendo la aserción de `exec java` (introducida en `T015`) para propagación directa de `SIGTERM` a `PID 1` (`FR-004`, `FR-005`, `D-04`, `D-05`, `contracts/02`)
- [ ] T021 [P] [US3] Ampliar `easyeat/backend/src/test/java/com/easyeat/config/BackendResourceGovernanceConfigurationTest.java` (RED) validando `server.shutdown=graceful`, `spring.lifecycle.timeout-per-shutdown-phase=${SERVER_SHUTDOWN_TIMEOUT:20s}` (y su override por env), `spring.task.execution.shutdown.await-termination=true`, `await-termination-period=${SPRING_TASK_EXECUTION_SHUTDOWN_AWAIT_TERMINATION_PERIOD:15s}` (y su override por env) y `management.endpoint.health.probes.enabled=true` sin alterar `exposure.include=health` ni `show-details=when-authorized` (`FR-005`, `FR-008`, `D-05`, `contracts/04`)
- [ ] T022 [P] [US3] Ampliar `easyeat/backend/src/test/java/com/easyeat/config/ActuatorHealthEndpointIntegrationTest.java` (RED) verificando acceso anónimo `200 OK` `{"status":"UP"}` en `GET /actuator/health/liveness` y `GET /actuator/health/readiness` sin detalles internos, y verificando que `GET /actuator/metrics` no queda expuesto públicamente (`FR-005`, `SC-004`, `D-05`, `contracts/04`)
- [ ] T023 [US3] Ejecutar `mvn test -Dtest=BackendDockerfileContractTest,BackendResourceGovernanceConfigurationTest,ActuatorHealthEndpointIntegrationTest` en `easyeat/backend/` y confirmar fallo esperado (RED)

### Implementación para User Story 3 (TDD — GREEN)

- [ ] T024 [P] [US3] Configurar `server.shutdown: graceful`, `spring.lifecycle.timeout-per-shutdown-phase: ${SERVER_SHUTDOWN_TIMEOUT:20s}`, `spring.task.execution.shutdown.await-termination: true`, `spring.task.execution.shutdown.await-termination-period: ${SPRING_TASK_EXECUTION_SHUTDOWN_AWAIT_TERMINATION_PERIOD:15s}` y `management.endpoint.health.probes.enabled: true` en `easyeat/backend/src/main/resources/application.yml` (`FR-005`, `D-05`, `contracts/04`)
- [ ] T025 [P] [US3] Agregar `"/actuator/health/liveness"` y `"/actuator/health/readiness"` a `permitAll()` junto a `"/actuator/health"` en `easyeat/backend/src/main/java/com/easyeat/config/SecurityConfig.java` sin habilitar `/actuator/**` ni alterar permisos de los 4 roles (`FR-005`, `FR-008`, `D-05`, `contracts/04`)
- [ ] T026 [US3] Actualizar `easyeat/backend/Dockerfile` incorporando extracción Spring Boot 3.3 (`java -Djarmode=tools -jar /workspace/target/*.jar extract --destination /workspace/extracted`, copiando por separado `COPY --from=builder /workspace/extracted/lib/ /app/lib/` y `COPY --from=builder /workspace/extracted/*.jar /app/app.jar`) y entrenamiento/carga condicional de AppCDS (`/app/application.jsa` con propietario `easyeat:easyeat` entrenado en runtime sin conexión JDBC real mediante `--spring.flyway.enabled=false`, `--spring.jpa.hibernate.ddl-auto=none`, `--spring.datasource.hikari.initialization-fail-timeout=-1`, `--spring.jpa.database=POSTGRESQL`, `--spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.PostgreSQLDialect`, `--spring.sql.init.mode=never`, `-Dspring.context.exit=onRefresh`, cargado vía `JVM_CDS_OPTS` con `-Xshare:auto`) (`FR-004`, `FR-005`, `D-04`, `D-05`, `contracts/02`)
- [ ] T027 [US3] Ejecutar verificación GREEN automatizada de US3 (`mvn test -Dtest=BackendDockerfileContractTest,BackendResourceGovernanceConfigurationTest,ActuatorHealthEndpointConfigurationYamlTest,ActuatorHealthEndpointIntegrationTest` en `easyeat/backend/`) confirmando paso de RED a GREEN (`SC-004`, `SC-006`)
- [ ] T028 [US3] Ejecutar compuerta empírica de `FR-004` / `SC-004` (decisión Tasks Q3) midiendo arranque en frío bajo `--cpus=0.1 --memory=512m --memory-swap=512m` para `extract` vs `extract + AppCDS` comparados *apples-to-apples* contra la línea base local de `T002` en el mismo host y validando `SIGTERM` (`docker stop --time=25`) con tráfico activo y en reposo (`< 20 s`, exit `0`); conservar AppCDS únicamente si completa limpio en build y aporta `≥ 10 %` adicional sobre `extract` (o alcanza `≥ 35 %` total sobre `T002`) manteniendo reposo `≤ 290 MB` y compatibilidad con overrides Tier 2/3, caso contrario retirar `/app/application.jsa` y `JVM_CDS_OPTS` de `easyeat/backend/Dockerfile` sin dejar configuración muerta (`FR-004`, `SC-004`, Edge Case 4, Edge Case 5)

**Checkpoint**: User Story 3 completa con optimización de arranque respaldada por evidencia medida, sondas `liveness`/`readiness` públicas sin métricas expuestas y apagado ordenado `< 20 s`.

---

## Phase 6: User Story 4 — Higiene operativa SaaS y acotamiento de estructuras en memoria (Priority: P2)

**GitHub Issue**: [#540](https://github.com/ValentinoCarmonaS/G12---GDSI/issues/540)

**Goal**: Imponer tope máximo parametrizable de `10.000` entradas por defecto en `RateLimitingService` (correo e IP) y `PasswordResetService` (enfriamiento de recuperación), activar purga proactiva por TTL (`Scheduler.systemScheduler()`) en las 7 cachés Caffeine del backend, suprimir `UserDetailsServiceAutoConfiguration` (cero contraseñas temporales en logs) y desactivar JMX, `spring.application.admin` y `hibernate.format_sql` en producción (conservando `format_sql: true` en `dev` y `local`).

**Independent Test**: Ejecutar pruebas unitarias de saturación con `50 000` orígenes distintos verificando retención `≤ 10.000` y purga proactiva por TTL en las 7 cachés, junto con pruebas de contexto y revisión de logs de arranque confirmando `0` advertencias de contraseñas temporales y propiedades productivas limpias (`SC-005`).

### Tests para User Story 4 (TDD — RED primero)

> **NOTA: Escribir y ejecutar estas pruebas PRIMERO, confirmando que FALLAN (RED) antes de implementar el código productivo.**

- [ ] T029 [P] [US4] Ampliar `easyeat/backend/src/test/java/com/easyeat/auth/security/RateLimitingServiceTest.java` (RED) validando saturación con `50 000` correos y `50 000` IPs distintos (`<= 10.000` retenidos por estructura), sobreescritura configurable de topes vía `String`, guarda defensiva ante `null`, `""`, no numérico o `<= 0 -> 10.000`, preservación del bloqueo a atacante activo bajo saturación y purga proactiva por TTL (`FR-006`, `SC-005`, `D-06`, `contracts/03`, Edge Case 2, Edge Case 3)
- [ ] T030 [P] [US4] Ampliar `easyeat/backend/src/test/java/com/easyeat/auth/service/PasswordResetServiceTest.java` (RED) validando saturación con `50 000` correos distintos (`<= 10.000` retenidos en `emailCooldownCache`), sobreescritura configurable vía `String`, guarda defensiva ante `null`, `""`, no numérico o `<= 0 -> 10.000` y purga proactiva al vencer el TTL de `60 s` (`FR-006`, `SC-005`, `D-06`, `contracts/03`, Edge Case 2)
- [ ] T031 [P] [US4] Ampliar pruebas RED de purga proactiva por TTL (expiración sin tráfico posterior preservando constantes y contratos de Spec `028`) en `easyeat/backend/src/test/java/com/easyeat/auth/cache/UserSessionCacheTest.java`, `easyeat/backend/src/test/java/com/easyeat/catalog/cache/BrandingCacheTest.java`, `easyeat/backend/src/test/java/com/easyeat/operations/cache/OperatingScheduleCacheTest.java` y `easyeat/backend/src/test/java/com/easyeat/profile/cache/DietaryTaxonomyCacheTest.java` (`FR-006`, `FR-008`, `SC-005`, `D-06`, `contracts/03`)
- [ ] T032 [P] [US4] Ampliar `easyeat/backend/src/test/java/com/easyeat/config/BackendResourceGovernanceConfigurationTest.java` (RED) verificando exclusión de `UserDetailsServiceAutoConfiguration` (ausencia de `InMemoryUserDetailsManager` y `0` líneas `"Using generated security password"` en contexto Spring), `spring.jmx.enabled=false`, `spring.application.admin.enabled=false`, `spring.jpa.show-sql=false` y `spring.jpa.properties.hibernate.format_sql=false` en `application.yml`, `format_sql=true` en `application-dev.yml` y `application-local.yml`, y resolución/override por env (incluyendo fallback ante `""`) de `APP_SECURITY_RATE_LIMITING_LOGIN_MAX_EMAIL_ENTRIES`, `APP_SECURITY_RATE_LIMITING_LOGIN_MAX_IP_ENTRIES` y `APP_SECURITY_PASSWORD_RESET_COOLDOWN_MAX_ENTRIES` (`FR-006`, `FR-007`, `SC-005`, `D-06`, `D-07`, `contracts/03`, `contracts/04`)
- [ ] T033 [US4] Ejecutar `mvn test -Dtest=RateLimitingServiceTest,PasswordResetServiceTest,UserSessionCacheTest,BrandingCacheTest,OperatingScheduleCacheTest,DietaryTaxonomyCacheTest,BackendResourceGovernanceConfigurationTest` en `easyeat/backend/` y confirmar fallo esperado (RED)

### Implementación para User Story 4 (TDD — GREEN)

- [ ] T034 [P] [US4] Actualizar `easyeat/backend/src/main/java/com/easyeat/auth/security/RateLimitingService.java` aplicando `maximumSize` configurable vía `String` en constructor `@Autowired` (`app.security.rate-limiting.login.max-email-entries:10000`, `max-ip-entries:10000`, parseo defensivo `null`/`""`/no numérico/`<= 0 -> 10000`) y `.scheduler(Scheduler.systemScheduler())` en `emailAttempts` e `ipAttempts`, preservando `RateLimitingService()` y constantes públicas (`FR-006`, `FR-008`, `D-06`, `contracts/03`, Edge Case 2)
- [ ] T035 [P] [US4] Actualizar `easyeat/backend/src/main/java/com/easyeat/auth/service/PasswordResetService.java` aplicando `maximumSize` configurable vía `String` (`app.security.password-reset.cooldown-max-entries:10000`, parseo defensivo `null`/`""`/no numérico/`<= 0 -> 10000`) y `.scheduler(Scheduler.systemScheduler())` en `emailCooldownCache`, preservando el constructor público de 5 argumentos (`FR-006`, `FR-008`, `D-06`, `contracts/03`, Edge Case 2)
- [ ] T036 [P] [US4] Activar purga proactiva `.scheduler(Scheduler.systemScheduler())` en `easyeat/backend/src/main/java/com/easyeat/auth/cache/UserSessionCache.java`, `easyeat/backend/src/main/java/com/easyeat/catalog/cache/BrandingCache.java`, `easyeat/backend/src/main/java/com/easyeat/operations/cache/OperatingScheduleCache.java` y `easyeat/backend/src/main/java/com/easyeat/profile/cache/DietaryTaxonomyCache.java` manteniendo intactos sus constructores, constantes y listeners JPA de Spec `028` (`FR-006`, `FR-008`, `D-06`, `contracts/03`)
- [ ] T037 [P] [US4] Excluir `UserDetailsServiceAutoConfiguration` mediante `@SpringBootApplication(exclude = {UserDetailsServiceAutoConfiguration.class})` en `easyeat/backend/src/main/java/com/easyeat/EasyEatApplication.java` (`FR-007`, `SC-005`, `D-07`, `contracts/04`)
- [ ] T038 [P] [US4] Declarar en `easyeat/backend/src/main/resources/application.yml` `spring.jmx.enabled: false`, `spring.application.admin.enabled: false`, `spring.jpa.show-sql: false`, `spring.jpa.properties.hibernate.format_sql: false` y las propiedades `max-email-entries`, `max-ip-entries` y `cooldown-max-entries` (default `10000`), y configurar `hibernate.format_sql: true` en `easyeat/backend/src/main/resources/application-dev.yml` y `easyeat/backend/src/main/resources/application-local.yml` (`FR-006`, `FR-007`, `D-06`, `D-07`, `contracts/03`, `contracts/04`)
- [ ] T039 [US4] Ejecutar verificación GREEN de US4 (`mvn test -Dtest=RateLimitingServiceTest,PasswordResetServiceTest,UserSessionCacheTest,BrandingCacheTest,OperatingScheduleCacheTest,DietaryTaxonomyCacheTest,SessionAndMetadataCacheCoherenceIntegrationTest,BackendResourceGovernanceConfigurationTest` en `easyeat/backend/`) confirmando paso de RED a GREEN (`SC-005`, `SC-006`)

**Checkpoint**: User Story 4 completa; las 7 cachés Caffeine cuentan con purga proactiva, las 3 estructuras expuestas a tráfico externo están acotadas a `10.000` entradas parametrizables y el arranque productivo está libre de credenciales temporales de desarrollo y utilidades locales.

---

## Phase 7: User Story 5 — Coherencia contractual con Spec 017 y guía de escalado (Priority: P2)

**GitHub Issue**: [#541](https://github.com/ValentinoCarmonaS/G12---GDSI/issues/541)

**Goal**: Consolidar la enmienda contractual de Spec `017` en `verify-backend-image.sh` y `BackendDockerfileContractTest.java` (alineados al resultado final de `T028`) y publicar directamente en `README.md` la guía operativa de los 3 tiers (`512 MB`, `1–2 GB`, `4+ GB`) junto con los criterios arquitectónicos de evolución multi-réplica.

**Independent Test**: Ejecutar `verify-backend-image.sh` y `BackendDockerfileContractTest` contra la imagen construida confirmando validación de usuario `easyeat`, `0` `.java`, ausencia de `mvn`, ausencia de `-XX:MaxRAMPercentage=75.0`, overrides efectivos por env y presencia de la guía de 3 tiers + multi-réplica en `README.md` (`SC-006`).

### Tests y verificación contractual para User Story 5 (TDD — RED primero)

> **NOTA: Actualizar primero las verificaciones contractuales para confirmar cobertura completa de [Contrato 02](./contracts/02-packaged-image-contract.md) y detectar cualquier desvío.**

- [ ] T040 [P] [US5] Actualizar `easyeat/backend/src/test/resources/scripts/verify-backend-image.sh` para preservar las comprobaciones de `017` (`easyeat`, `0` archivos `.java`, ausencia de `mvn`, bases Alpine), retirar la exigencia obsoleta de `-XX:MaxRAMPercentage=75.0` y validar `exec java`, `-XX:+UseContainerSupport`, defaults parametrizables `512 MB` y sobreescritura efectiva de variables de entorno sobre la misma imagen (`FR-009`, `SC-003`, `SC-006`, `D-09`, `contracts/02`)
- [ ] T041 [P] [US5] Consolidar `easyeat/backend/src/test/java/com/easyeat/config/BackendDockerfileContractTest.java` alineado al resultado empírico definitivo de `T028` (conservación o retiro limpio de AppCDS) verificando todos los invariantes de [Contrato 02](./contracts/02-packaged-image-contract.md) (`FR-009`, `SC-006`, `D-09`)

### Implementación documental y validación para User Story 5 (GREEN)

- [ ] T042 [US5] Publicar directamente en `README.md` la sección operativa de **Despliegue, perfiles de recursos por tier y escalabilidad** con los perfiles validados de variables de entorno para `512 MB` (Render Free), `1–2 GB` (Railway inicial) y `4+ GB` (Railway institucional `~20.000` comensales / `4` sedes) y los criterios arquitectónicos para evolución multi-réplica, y sincronizar `easyeat/backend/.env.example` con el resultado definitivo de `T028` (incluyendo variables de `US3`/`US4` y retirando `JVM_CDS_OPTS` si AppCDS se descartó) en alineación 1:1 con [Contrato 01](./contracts/01-runtime-resource-governance-contract.md) (`FR-009`, `US2`, `US5`, `D-09`, Plan A4, Edge Case 5)
- [ ] T043 [US5] Construir la imagen final `easyeat-backend:029` y ejecutar `sh easyeat/backend/src/test/resources/scripts/verify-backend-image.sh easyeat-backend:029 easyeat/backend/Dockerfile` junto a `mvn test -Dtest=BackendDockerfileContractTest,BackendDockerignoreTest` en `easyeat/backend/` confirmando salida `100 %` en verde (`FR-009`, `SC-006`)

**Checkpoint**: Todos los contratos heredados de Spec `017`, la guía operativa por tier en `README.md` y la validación de imagen quedan 100 % sincronizados y en verde.

---

## Phase 8: Polish & Cross-Cutting Concerns (cierre empírico y cero regresiones)

**GitHub Issue**: [#542](https://github.com/ValentinoCarmonaS/G12---GDSI/issues/542)

**Purpose**: Validar la suite completa del backend (`SC-006`), ejecutar la verificación empírica de cierre de `quickstart.md` (`SC-001`–`SC-005`) sin versionar scripts temporales y certificar limpieza total del diff.

- [ ] T044 Ejecutar suite completa de pruebas y cobertura del backend (`mvn verify` en `easyeat/backend/`, validando gate JaCoCo `≥ 80 %` en `LINE` e `INSTRUCTION` y cero regresiones sobre `001`–`028`) (`FR-008`, `SC-006`)
- [ ] T045 Ejecutar validación empírica de cierre siguiendo `specs/029-backend-resource-efficiency/quickstart.md` sobre la imagen `easyeat-backend:029` bajo `--memory=512m --memory-swap=512m --cpus=0.1` (`SC-001`: `800` solicitudes en ráfagas de `40` concurrentes con fotografías de `5 MB` al `100 %` de éxito y `0` reinicios; `SC-002`: reposo `≤ 290 MB`, pico `≤ 430 MB`, margen `≥ 80 MB`; `SC-003`: overrides Tier 2/3 en la misma imagen; `SC-004`: mejora de cold start y `SIGTERM < 20 s`; `SC-005`: `0` passwords temporales en logs) sin versionar scripts temporales (`SC-001`, `SC-002`, `SC-003`, `SC-004`, `SC-005`)
- [ ] T046 Auditar `git status` y `git diff` finales confirmando cero modificaciones en `easyeat/frontend/`, cero migraciones en `easyeat/backend/src/main/resources/db/migration/`, cero dependencias nuevas en `easyeat/backend/pom.xml`, cero scripts temporales de estrés versionados y trazabilidad completa respecto de `specs/029-backend-resource-efficiency/spec.md` y `specs/029-backend-resource-efficiency/plan.md` (`FR-008`, `FR-009`, Principios V y VII)

---

## Dependencies & Execution Order

### Phase Dependencies

- **Phase 1 (Setup)**: Sin dependencias — inicia inmediatamente.
- **Phase 2 (Foundational)**: Depende de Phase 1 — bloquea el inicio de todas las historias de usuario para resguardar invariantes de `017`/`028`.
- **Phase 3 (`US1`, P1 — MVP)**: Depende de Phase 2. Modifica por primera vez `Dockerfile` y `application.yml`.
- **Phase 4 (`US2`, P1)**: Depende de `US1` en `Dockerfile` y `application.yml` (parametriza los valores base establecidos en `US1`); la tarea de `UserSessionCache` (`T013`, `T017`) y `.env.example` (`T018`) son independientes de `Dockerfile`.
- **Phase 5 (`US3`, P2)**: Depende de `US2` en `Dockerfile` y `application.yml` (incorpora `jarmode=tools extract`, `exec java`, AppCDS y `graceful shutdown`); `SecurityConfig` (`T025`) y `ActuatorHealthEndpointIntegrationTest` (`T022`) son paralelizables dentro de la fase.
- **Phase 6 (`US4`, P2)**: Independiente de `Dockerfile` (`US1`–`US3` en `Dockerfile`); coordina únicamente la sección de propiedades de higiene/rate-limit en `application.yml` y la purga proactiva en `UserSessionCache` (tras `T017`). Puede ejecutarse en paralelo a `US3` salvo la edición de `application.yml`.
- **Phase 7 (`US5`, P2)**: Depende de `T028` (`US3`, decisión definitiva de AppCDS) y `T018` (`US2`, `.env.example`) para consolidar `verify-backend-image.sh`, `BackendDockerfileContractTest` y `README.md`.
- **Phase 8 (Polish)**: Depende de la finalización de `US1`–`US5`.

### Within Each User Story

1. Escribir pruebas RED y ejecutarlas para confirmar fallo antes de editar código productivo.
2. Implementar cambios mínimos cohesivos para pasar de RED a GREEN.
3. Ejecutar verificación GREEN de la historia antes de avanzar al siguiente incremento.

### Parallel Opportunities

- **US1**: `T005` y `T006` (tests RED en archivos distintos); `T008` (`Dockerfile`) y `T009` (`application.yml`).
- **US2**: `T011`, `T012` y `T013` (tests RED en archivos distintos); `T015` (`Dockerfile`), `T016` (`application.yml`), `T017` (`UserSessionCache.java`) y `T018` (`.env.example`).
- **US3**: `T020`, `T021` y `T022` (tests RED en archivos distintos); `T024` (`application.yml`) y `T025` (`SecurityConfig.java`).
- **US4**: `T029`, `T030`, `T031` y `T032` (tests RED en archivos distintos); `T034` (`RateLimitingService`), `T035` (`PasswordResetService`), `T036` (4 cachés `028`), `T037` (`EasyEatApplication`) y `T038` (`application*.yml`).
- **US5**: `T040` (`verify-backend-image.sh`) y `T041` (`BackendDockerfileContractTest`).

---

## Parallel Example: User Story 4

```bash
# Lanzar en paralelo las pruebas RED de US4 (archivos independientes):
Task: "T029 [P] [US4] Ampliar RateLimitingServiceTest.java (saturacion 50 000 <= 10.000 + TTL proactivo)"
Task: "T030 [P] [US4] Ampliar PasswordResetServiceTest.java (saturacion 50 000 <= 10.000 + TTL proactivo)"
Task: "T031 [P] [US4] Ampliar UserSessionCacheTest, BrandingCacheTest, OperatingScheduleCacheTest y DietaryTaxonomyCacheTest (TTL proactivo)"
Task: "T032 [P] [US4] Ampliar BackendResourceGovernanceConfigurationTest.java (higiene productiva FR-007)"

# Tras confirmar RED (T033), implementar en paralelo (archivos independientes):
Task: "T034 [P] [US4] Acotar RateLimitingService.java + Scheduler.systemScheduler()"
Task: "T035 [P] [US4] Acotar PasswordResetService.java + Scheduler.systemScheduler()"
Task: "T036 [P] [US4] Activar Scheduler.systemScheduler() en las 4 caches de Spec 028"
Task: "T037 [P] [US4] Excluir UserDetailsServiceAutoConfiguration en EasyEatApplication.java"
Task: "T038 [P] [US4] Configurar higiene productiva en application.yml, application-dev.yml y application-local.yml"
```

---

## Implementation Strategy

### MVP First (User Story 1 Only)

1. Completar **Phase 1 (Setup)** y **Phase 2 (Foundational)** para asegurar la línea base y proteger invariantes de `017`/`028`.
2. Completar **Phase 3 (`US1`)** en ciclo TDD `RED -> GREEN`: elimina inmediatamente la causa crítica de los reinicios OOM en `512 MB`.
3. **STOP and VALIDATE**: Confirmar en verde `BackendDockerfileContractTest`, `BackendResourceGovernanceConfigurationTest` y el margen de memoria bajo `512 MB`.

### Incremental Delivery

1. **Setup + Foundational** → red de seguridad lista.
2. **US1 (P1 — MVP)** → estabilidad en `512 MB`, Tomcat y `@Async` acotados.
3. **US2 (P1)** → escalabilidad 12-Factor completa sin reconstrucción (`512 MB` → `1–2 GB` → `4+ GB`).
4. **US3 (P2)** → arranque en frío optimizado con compuerta empírica AppCDS, `liveness`/`readiness` y apagado ordenado `< 20 s`.
5. **US4 (P2)** → rate limit y cooldown acotados a `10.000`, purga proactiva en las 7 cachés e higiene productiva sin passwords temporales.
6. **US5 (P2)** → `verify-backend-image.sh`, `BackendDockerfileContractTest` consolidado y guía operativa por tier en `README.md`.
7. **Polish** → `mvn verify` 100 % verde + validación empírica de cierre de `quickstart.md` (`SC-001`–`SC-006`).

---

## Notes

- Ninguna tarea modifica `easyeat/frontend/`, migraciones Flyway ni contratos públicos de negocio (`FR-008`).
- No se versionan scripts permanentes de estrés ni jobs adicionales en CI (aclaración vinculante del 28/11/2026); `T002`, `T028` y `T045` ejecutan validaciones empíricas reproducibles siguiendo `quickstart.md`.
- Las tareas marcadas `[P]` operan sobre archivos disjuntos y pueden ejecutarse concurrentemente dentro de su fase tras cumplir las dependencias previas.
- Confirmar siempre el estado **RED** antes de aplicar código productivo y confirmar **GREEN** en cada checkpoint de historia.
