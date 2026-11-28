# Plan de implementación: eficiencia de recursos, gobernanza de memoria y escalabilidad 12-Factor del backend

**Branch**: `029-backend-resource-efficiency` | **Date**: 28/11/2026 | **Spec**: [spec.md](./spec.md)

**Input**: Feature specification from `specs/029-backend-resource-efficiency/spec.md`

---

## Summary

Este plan diseña la remediación estructural y evolución SaaS 12-Factor del backend de EasyEat (`easyeat/backend`) para eliminar de raíz las terminaciones por agotamiento de memoria (`Ran out of memory (used over 512MB)`) y los arranques en frío de `205–226 s` en capa gratuita (`512 MB` RAM sin swap, `0,1` vCPU), habilitando al mismo tiempo escalado vertical sin cambios de código ni reconstrucción de imagen hacia instancias pagas (`1–2 GB` y `4+ GB` orientadas a instituciones de `~20.000` usuarios en `4` sedes).

El diseño ataca las cuatro causas raíz validadas y cubre `US1`–`US5`, `FR-001`–`FR-009` y `SC-001`–`SC-006` en cinco frentes cohesivos y desacoplados, sin nuevas dependencias ni cambios en frontend, rutas de negocio o esquema de base de datos:
1. **Gobernanza integral de memoria JVM y empaquetado 12-Factor (`FR-001`, `FR-003`, `FR-004`)**: reemplazo del techo obsoleto `-XX:MaxRAMPercentage=75.0` por presupuestos explícitos y coordinados para `512 MB` (`-XX:+UseContainerSupport`, `-XX:+ExitOnOutOfMemoryError`, `-XX:+UseSerialGC`, `-Xms64m -Xmx176m`, `-XX:MaxMetaspaceSize=112m`, `-XX:ReservedCodeCacheSize=32m`, `-XX:MaxDirectMemorySize=32m`, `-Xss256k`, `-XX:TieredStopAtLevel=1`, `-XX:MinHeapFreeRatio=20 -XX:MaxHeapFreeRatio=40`) inyectados mediante `ENTRYPOINT ["sh", "-c", "... exec java ..."]` con expansión POSIX `${VAR:-default}`, sanitización (`unset`) de variables vacías de Spring/aplicación antes de `exec java` (resiliente a `""` y con propagación directa de `SIGTERM` a `PID 1`), más preparación de arranque en fase de construcción mediante `jarmode=tools extract` (`/app/app.jar` + `/app/lib/*.jar`) y AppCDS dinámico (`-Xshare:auto`, conservado únicamente si supera la compuerta empírica bajo `0,1` vCPU / `512 MB`).
2. **Regulación de concurrencia HTTP, timeouts de socket y ejecución asíncrona (`FR-002`, `FR-003`)**: acotamiento por defecto en `application.yml` de Tomcat (`threads.max=20`, `min-spare=4`, `max-connections=100`, `accept-count=50`, `connection-timeout=15s`, `keep-alive-timeout=30s`) y del ejecutor `@Async` (`core-size=2`, `max-size=4`, `queue-capacity=50`, `allow-core-thread-timeout=true`, rechazo explícito `AbortPolicy`, `await-termination=15s`), manteniendo los enteros literales de HikariCP (`5`, `5`, `30000`, `5000`) sobreescribibles mediante *relaxed binding* de Spring Boot para preservar los contratos de `017` y `028`.
3. **Sondas de ciclo de vida y apagado ordenado (`FR-005`)**: habilitación de `management.endpoint.health.probes.enabled: true` preservando `exposure.include: health` y `show-details: when-authorized` (cero métricas públicas), autorización explícita en `SecurityConfig` de `"/actuator/health/liveness"` y `"/actuator/health/readiness"`, y `server.shutdown: graceful` con ventana de drenaje configurable (`20s` por defecto) integrada al cierre del ejecutor `@Async` y HikariCP.
4. **Acotamiento estricto de estructuras en memoria, purga proactiva e higiene productiva (`FR-006`, `FR-007`)**: tope configurable de `10.000` entradas por defecto en `RateLimitingService` (correo e IP) y `PasswordResetService` (enfriamiento de recuperación), tope configurable en `UserSessionCache` (`2.000` por defecto, `10.000+` en tiers pagos), activación de `Scheduler.systemScheduler()` en las 7 cachés Caffeine del backend, exclusión de `UserDetailsServiceAutoConfiguration` en `EasyEatApplication` (eliminando el gestor en memoria y contraseñas temporales en logs), `spring.jmx.enabled: false`, `spring.application.admin.enabled: false` y `hibernate.format_sql: false` en producción (conservado en `dev` y `local`).
5. **Enmienda contractual de Spec `017` y guía de escalado (`FR-008`, `FR-009`)**: actualización de `BackendDockerfileContractTest.java`, `verify-backend-image.sh`, `easyeat/backend/.env.example` y publicación de los perfiles validados de `512 MB` / `1–2 GB` / `4+ GB` y criterios multi-réplica directamente en `README.md`, preservando intactos los contratos funcionales, de transporte y de caché de Spec `028` y las garantías de aislamiento de Spec `017`.

---

## Technical Context

**Language/Version**: Java 21 (LTS, Eclipse Temurin 21 Alpine).

**Primary Dependencies**: Sin dependencias nuevas. Se reutilizan exclusivamente las dependencias ya declaradas en `easyeat/backend/pom.xml`: Spring Boot `3.3.4` (`spring-boot-starter-web` con Tomcat embebido, `spring-boot-starter-security`, `spring-boot-starter-data-jpa`, `spring-boot-starter-validation`, `spring-boot-starter-actuator`, `spring-boot-starter-mail`), PostgreSQL JDBC Driver, Flyway Core + `flyway-database-postgresql`, `com.github.ben-manes.caffeine:caffeine` (Caffeine 3.x con `Scheduler.systemScheduler()`), JJWT `0.12.6`.

**Storage**: PostgreSQL 16 (Neon Free administrado en producción con TLS `sslmode=require`; Testcontainers `postgresql:16-alpine` en pruebas). **Sin cambios en esquema ni migraciones Flyway** (`FR-008`). Pool HikariCP preservado con literales enteros en `application.yml` (`maximum-pool-size: 5`, `minimum-idle: 5`, `connection-timeout: 30000`, `validation-timeout: 5000`, `idle-timeout: 600000`, `max-lifetime: 1800000`) y sobreescribible vía *relaxed binding* (`SPRING_DATASOURCE_HIKARI_*`).

**Testing**: JUnit 5, Mockito, Spring Security Test, Testcontainers PostgreSQL `1.21.4`, `mvn verify` con gate JaCoCo `≥ 80 %` en `LINE` e `INSTRUCTION`, pruebas estructurales de contenedor (`BackendDockerfileContractTest`, `BackendDockerignoreTest`, `verify-backend-image.sh`) y validación empírica de cierre bajo Docker `512 MB` sin swap y `0,1` vCPU (`quickstart.md`, sin versionar script permanente de estrés ni job adicional de CI).

**Target Platform**: Contenedor Linux (`eclipse-temurin:21-jre-alpine`, usuario `easyeat` no-root) desplegado hoy en Render Free (`512 MB` RAM sin swap, `0,1` vCPU) y portable sin reconstrucción a instancias pagas como Railway (`1–2 GB` y `4+ GB` RAM, múltiples vCPU).

**Project Type**: Servicio web backend REST (monolito modular Spring Boot en `easyeat/backend`, dentro del monorepo full-stack EasyEat; alcance autorizado single-tier backend + empaquetado de despliegue).

**Performance Goals**:
- Memoria residente en `512 MB` sin swap: reposo `≤ 290 MB` (`≤ 57 %` del límite), pico bajo `800` solicitudes en ráfagas de `40` concurrentes (incluyendo fotos de `5 MB`) `≤ 430 MB` con margen libre `≥ 80 MB` y `0` reinicios (`SC-001`, `SC-002`).
- Arranque en frío bajo `0,1` vCPU y `512 MB`: mejora `≥ 20 %` respecto de la línea base local sin optimizar medida en el mismo host bajo restricciones idénticas (referencia histórica en Render Free: `205–226 s`), conservando AppCDS únicamente si completa limpio en build y aporta `≥ 10 %` adicional sobre `extract` o alcanza `≥ 35 %` total sin degradar los `≤ 290 MB` ni los overrides de Tier 2/3 (`SC-004`).
- Apagado ordenado ante `SIGTERM`: `100 %` de solicitudes aceptadas finalizadas y salida limpia en `< 20` segundos (`SC-004`).
- Preservación íntegra de los objetivos de latencia y caché de Spec `028` (`SC-006`).

**Constraints**:
- Alcance exclusivo backend + empaquetado + contratos/documentación operativa (autorización humana single-tier de Principio X del 28/11/2026); cero modificaciones en frontend, rutas/esquemas REST de negocio, permisos de los 4 roles o migraciones BD (`FR-008`).
- Cero dependencias nuevas; sin Redis, S3/R2, Kafka, CDN ni servicios pagos dentro de la implementación (`spec.md §Assumptions`).
- Prohibido reintroducir `-XX:MaxRAMPercentage=75.0`.
- Compatibilidad estricta con tests heredados de YAML y caché (`NeonDataSourceConfigurationTest`, `NeonDataSourceConfigurationYamlTest`, `ActuatorHealthEndpointConfigurationYamlTest`, `ActuatorHealthEndpointIntegrationTest`, `HttpTransportOptimizationTest`, `UserSessionCacheTest`, `RateLimitingServiceTest`, `PasswordResetServiceTest`).
- No versionar script permanente de estrés ni job adicional de CI (aclaración 28/11/2026); no crear carpeta documental adicional (guía por tier directo en `README.md`, decisión A4 del 28/11/2026).

**Scale/Scope**: Instancia gratuita actual (`512 MB` / `0,1` vCPU) con escalabilidad vertical inmediata vía variables de entorno hacia `1–2 GB` y `4+ GB` (escenario institucional de `~20.000` comensales en `4` sedes) y criterios documentados de evolución multi-réplica (`FR-003`, `FR-009`).

---

## Constitution Check

*GATE: Evaluación obligatoria contra `.specify/memory/constitution.md` (v2.1.1) — Pre-diseño y re-evaluación Post-diseño.*

| Principio Constitucional | Pre-diseño | Post-diseño | Evidencia y cumplimiento |
|---|---|---|---|
| **I. La especificación es la fuente de verdad** | PASS | PASS | Todo el plan, `research.md`, `data-model.md`, `contracts/01..04` y `quickstart.md` derivan estrictamente de `spec.md` (`US1`–`US5`, `FR-001`–`FR-009`, `SC-001`–`SC-006`, aclaraciones del 28/11/2026) y enmiendan de forma explícita y trazable el techo obsoleto del `75 %` de Spec `017`. |
| **II. Especificación antes de implementación** | PASS | PASS | Se ejecuta únicamente la fase de planificación técnica (`speckit-plan`) sobre una especificación en estado `Approved`, sin generar `tasks.md` ni código productivo. |
| **III. Verificación estratificada proporcional al riesgo** | PASS | PASS | El diseño define pruebas unitarias de saturación (`50 000` orígenes) y purga proactiva, pruebas de contexto/higiene/configuración, pruebas contractuales de imagen (`BackendDockerfileContractTest`, `verify-backend-image.sh`), suite completa `mvn verify` (`SC-006`) y verificación empírica reproducible en `512 MB` / `0,1` vCPU (`quickstart.md`), cubriendo explícitamente los 7 edge cases. |
| **IV. Diseño simple, cohesivo y justificado** | PASS | PASS | Cero dependencias nuevas y cero abstracciones artificiales: expansión POSIX `${VAR:-default}` en `Dockerfile`, propiedades estándar de Spring Boot (`server.tomcat.*`, `server.shutdown`, `spring.task.execution.*`, `management.endpoint.health.probes`), `Scheduler.systemScheduler()` nativo de Caffeine y exclusión declarativa de `UserDetailsServiceAutoConfiguration`. Cada decisión está justificada en `research.md` (`D-01`–`D-09`). |
| **V. Alcance acotado** | PASS | PASS | Cero cambios en frontend, base de datos, endpoints de negocio o almacenamiento `BYTEA`; cada artefacto propuesto corresponde de forma directa a `FR-001`–`FR-009`. Se excluyen explícitamente Redis, S3/R2, Spring AOT y jobs de CI adicionales. |
| **VI. Deuda técnica controlada** | PASS | PASS | Resuelve las 4 causas raíz estructurales del OOM y la higiene productiva (en lugar de enmascarar logs o subir límites a ciegas) e incluye compuerta de descarte limpio para AppCDS si no demuestra ganancia empírica (`Edge Case 5`, cero configuración muerta). |
| **VII. Trazabilidad, consistencia y documentación** | PASS | PASS | Trazabilidad 1:1 completa entre `spec.md` → `research.md` (`D-01`–`D-09`) → `data-model.md` (3 entidades clave) → `contracts/01..04` → `quickstart.md` → archivos afectados en `Project Structure`. Se planifica actualizar `BackendDockerfileContractTest`, `verify-backend-image.sh`, `.env.example` y `README.md` para evitar deriva con Spec `017`. |
| **VIII. Evidencia sobre suposición y escalación** | PASS | PASS | Todo el repositorio relevante fue auditado antes de diseñar (detectando literales enteros en `NeonDataSourceConfigurationTest`, matchers faltantes de `/liveness` y `/readiness` en `SecurityConfig`, doble `@Async` en `OrderPaymentEventListener` → `OrderReceiptEmailService` y 7 cachés Caffeine); las 4 decisiones abiertas del frontier fueron consultadas y cerradas mediante `grill-me` el 28/11/2026. |
| **IX. Ingeniería sobre conveniencia** | PASS | PASS | Se prioriza corrección y seguridad operativa (`exec java` PID 1, `AbortPolicy` en `@Async` frente a `CallerRunsPolicy`, `-Xshare:auto` para no romper overrides en Railway, autorización estricta de `/liveness` y `/readiness` sin abrir `/actuator/**`, preservación de invariantes de `017` y `028`). |
| **X. Integridad vertical full-stack (Vertical Slices)** | PASS *(autorización single-tier)* | PASS *(autorización single-tier)* | Excepción explícitamente autorizada por el responsable del proyecto el 28/11/2026 (`spec.md §Cumplimiento constitucional de alcance`, sesión `grill-me` Q1) para alcance exclusivo backend + empaquetado de despliegue, dado que el incidente de memoria y arranque en frío es exclusivamente backend y la interfaz/contratos de los 4 roles permanecen invariantes (`FR-008`). Registrada en `Complexity Tracking`. |
| **XI. Gobernanza visual por rol y refactorización UI no regresiva** | PASS *(N/A — cero cambios UI)* | PASS *(N/A — cero cambios UI)* | No se modifica ningún componente, estilo, contrato `.DESIGN.md` ni prueba frontend; las interfaces de `Comensal`, `Mostrador`, `Chef` y `Administrador` permanecen intactas. |
| **Development Workflow — Estrategia de ramas (`constitution.md:L174`)** | PASS *(excepción autorizada)* | PASS *(excepción autorizada)* | Entrega consolidada de `US1`–`US5` en la rama única `029-backend-resource-efficiency` con commits atómicos por historia/fase, aprobada explícitamente por el responsable del proyecto el 28/11/2026 (`grill-me` / `speckit-analyze` Q3) y registrada en `Complexity Tracking`. |

**Resultado de compuertas**: PASS en Pre-diseño y PASS en Post-diseño. Ninguna violación constitucional sin justificar.

---

## Phase 0 — Outline & Research (Completada)

Todas las decisiones técnicas del contexto fueron auditadas en el código fuente existente y resueltas en [research.md](./research.md) bajo el formato `Decision / Rationale / Alternatives considered`:
- **D-01**: Gobernanza integral de memoria JVM por defecto para `512 MB` (`SerialGC`, `Xms64m`/`Xmx176m`, `MaxMetaspaceSize=112m`, `ReservedCodeCacheSize=32m`, `MaxDirectMemorySize=32m`, `Xss256k`, `TieredStopAtLevel=1`, `HeapFreeRatio`) y mecanismo 12-Factor `ENTRYPOINT ["sh", "-c", "exec java ..."]` con `${VAR:-default}` (`FR-001`, `FR-003`, `Q4`).
- **D-02**: Concurrencia HTTP Tomcat (`20`/`4`/`100`/`50`, `15s`/`30s`) y ejecutor `@Async` acotado (`2`/`4`/`50`, `AbortPolicy`, `await-termination=15s`) (`FR-002`, `SC-001`, `SC-005`).
- **D-03**: Mapa completo 12-Factor en 3 tiers (`512 MB`, `1–2 GB`, `4+ GB`) preservando enteros literales de HikariCP en `application.yml` con *relaxed binding* (`FR-003`, `FR-008`, `SC-003`).
- **D-04**: Empaquetado de arranque en frío basado en evidencia (`jarmode=tools extract` + AppCDS dinámico `-Xshare:auto` sujeto a ganancia medida; exclusión de Spring AOT) (`FR-004`, `SC-004`, `Q2`).
- **D-05**: Propagación directa de `SIGTERM` (`exec java` PID 1), sondas `liveness`/`readiness` bajo `/actuator/health` (sin métricas públicas, `permitAll()` explícito en `SecurityConfig`) y `server.shutdown: graceful` (`20s`) (`FR-005`, `SC-004`).
- **D-06**: Acotamiento de `RateLimitingService` (correo e IP) y `PasswordResetService` (`10.000` default sobreescribible), parametrización de `UserSessionCache` (`2.000` default sobreescribible) y purga proactiva `Scheduler.systemScheduler()` en las 7 cachés Caffeine (`FR-003`, `FR-006`, `SC-005`).
- **D-07**: Higiene productiva por defecto: exclusión de `UserDetailsServiceAutoConfiguration`, `spring.jmx.enabled: false`, `spring.application.admin.enabled: false`, `hibernate.format_sql: false` en producción (`true` en `dev`/`local`) (`FR-007`, `SC-005`).
- **D-08**: Preservación estricta de invariantes de Spec `017` y Spec `028` (`FR-008`, `SC-006`).
- **D-09**: Enmienda contractual de Spec `017` (`BackendDockerfileContractTest`, `verify-backend-image.sh`, `.env.example`, guía de 3 tiers + multi-réplica en `README.md`) sin versionar script permanente de estrés ni job adicional de CI (`FR-009`, `US5`, `A4`).

---

## Phase 1 — Design, Data Model, Contracts & Validation (Completada)

Artefactos de diseño generados:
- **Modelo de datos y entidades operativas**: [data-model.md](./data-model.md) — formaliza `Perfil de Gobernanza de Recursos en Tiempo de Ejecución`, `Entrada de Control de Tasa Acotada` (junto al inventario de purga proactiva de las 7 cachés) y `Contrato de Imagen Embalada`.
- **Contratos operativos y de interfaz**:
  - [contracts/01-runtime-resource-governance-contract.md](./contracts/01-runtime-resource-governance-contract.md)
  - [contracts/02-packaged-image-contract.md](./contracts/02-packaged-image-contract.md)
  - [contracts/03-bounded-in-memory-structures-contract.md](./contracts/03-bounded-in-memory-structures-contract.md)
  - [contracts/04-lifecycle-probes-and-shutdown-contract.md](./contracts/04-lifecycle-probes-and-shutdown-contract.md)
- **Guía de validación ejecutable**: [quickstart.md](./quickstart.md) — escenarios reproducibles por `US1`–`US5` y `SC-001`–`SC-006`.

---

## Matrices de trazabilidad obligatoria

### 1. Mapa de requisitos funcionales (`FR-001` a `FR-009` → artefactos del plan)

| Requisito | Historia | Decisión (`research.md`) | Modelo (`data-model.md`) | Contrato (`contracts/*`) | Validación (`quickstart.md`) |
|---|---|---|---|---|---|
| **FR-001** (Gobernanza integral de memoria por defecto `512 MB`) | US1 | D-01 | §1 Perfil de Gobernanza | `01-runtime-resource-governance §1`, `02-packaged-image §1–§2` | §3 US1 (`SC-001`, `SC-002`) |
| **FR-002** (Concurrencia Tomcat, timeouts `15 s`/`30 s` y ejecutor `@Async`) | US1 | D-02 | §1 Perfil de Gobernanza | `01-runtime-resource-governance §1–§2` | §3 US1, §3 US4 (`SC-001`, `SC-005`) |
| **FR-003** (Parametrización 12-Factor completa + caché de sesiones `2.000` default) | US2 | D-01, D-02, D-03, D-06 | §1 Perfil de Gobernanza, §2 Cachés | `01-runtime-resource-governance §1–§3`, `03-bounded-in-memory §2` | §3 US2 (`SC-003`) |
| **FR-004** (Preparación de arranque en build basada en evidencia) | US3 | D-04 | §3 Contrato de Imagen | `02-packaged-image §1` | §3 US3 (`SC-004`) |
| **FR-005** (`SIGTERM` a PID 1, `liveness`/`readiness` sin métricas públicas, shutdown `20 s`) | US3 | D-01, D-05 | §1 Perfil, §3 Contrato de Imagen | `02-packaged-image §1.2`, `04-lifecycle-probes-and-shutdown §1–§2` | §3 US3 (`SC-004`) |
| **FR-006** (Tope `10.000` en rate limit + password reset y purga proactiva en todas las cachés) | US4 | D-06 | §2 Entrada de Control de Tasa y 7 cachés | `03-bounded-in-memory §1–§3` | §3 US4 (`SC-005`) |
| **FR-007** (Higiene productiva: sin usuarios dev/passwords en logs, sin JMX/admin local ni `format_sql`) | US4 | D-07 | §3 Contrato de Imagen | `04-lifecycle-probes-and-shutdown §3` | §3 US4 (`SC-005`) |
| **FR-008** (Invariabilidad funcional, preservación de `017` y `028`) | US1–US5 | D-03, D-08 | §1–§3 (invariantes) | Notas de compatibilidad en `01`–`04` | §3 US5 (`SC-006`) |
| **FR-009** (Enmienda contractual de `017`, pruebas de imagen, perfiles 3 tiers + multi-réplica) | US2, US5 | D-09 | §1 Tiers, §3 Contrato de Imagen | `01-runtime-resource-governance §3`, `02-packaged-image §3` | §3 US5 (`SC-006`) |

### 2. Mapa de criterios de éxito (`SC-001` a `SC-006` → metas de diseño)

| Criterio | Meta medible exacta (`spec.md`) | Garantía estructural del diseño |
|---|---|---|
| **SC-001** | `800` solicitudes en ráfagas de `40` concurrentes (con fotos de `5 MB`) en `512 MB` sin swap → `100 %` éxito, `0` OOM, `0` reinicios | `SerialGC` + `Xmx176m` + áreas auxiliares acotadas + Tomcat `threads.max=20`, `max-connections=100`, `accept-count=50`, `connection-timeout=15s`, `keep-alive=30s` |
| **SC-002** | Reposo `≤ 290 MB` (`≤ 57 %` de `512 MB`), pico `≤ 430 MB`, margen libre `≥ 80 MB` | `-XX:TieredStopAtLevel=1` (ahorra `~40–65 MB`, elimina picos de `~53 MB`) + `SerialGC` + `MaxMetaspaceSize=112m` + `ReservedCodeCacheSize=32m` + `MaxDirectMemorySize=32m` + `Xss256k` + `MaxHeapFreeRatio=40` |
| **SC-003** | `100 %` de parámetros de memoria, compilación, concurrencia, timeouts, pool BD y caché de sesiones sobreescribibles por env sobre la misma imagen | Expansión POSIX `${VAR:-default}` en `Dockerfile` + placeholders `application.yml` + Spring *relaxed binding* en `spring.datasource.hikari.*` + `APP_CACHE_USER_SESSION_MAX_SIZE` |
| **SC-004** | Arranque en frío en `0,1` vCPU / `512 MB` mejora `≥ 20 %` respecto de la línea base local (`≥ 35 %` o `≥ 10 %` extra con AppCDS si pasa compuerta empírica); `liveness`/`readiness` consistentes; `SIGTERM` drena `100 %` y sale en `< 20 s` | `jarmode=tools extract` + AppCDS `-Xshare:auto` (sujeto a compuerta empírica contra línea base local) + `exec java` PID 1 + `probes.enabled=true` + `server.shutdown=graceful` (`20s`) + `@Async await-termination=15s` |
| **SC-005** | `0` advertencias de contraseñas temporales en arranque; `≤ 10.000` entradas retenidas ante `50 000` orígenes; purga proactiva por TTL; cola `@Async` acotada | Exclusión de `UserDetailsServiceAutoConfiguration` + `maximumSize=10000` (parametrizable) en `RateLimitingService` (x2) y `PasswordResetService` + `Scheduler.systemScheduler()` en las 7 cachés + `queue-capacity=50` con `AbortPolicy` |
| **SC-006** | `100 %` de suite backend y comprobaciones contractuales de imagen en verde sin degradar Spec `028` | Preservación de enteros literales HikariCP, GZIP, `exposure.include: health`, `show-details: when-authorized`, constructores/constantes de cachés y actualización trazable de `BackendDockerfileContractTest` y `verify-backend-image.sh` |

### 3. Mapa de Edge Cases → decisión de diseño explícita

| Edge Case (`spec.md`) | Decisión y control de diseño |
|---|---|
| Cargas/descargas binarias concurrentes de `5 MB` | Tomcat acotado (`threads.max=20`, `max-connections=100`, `accept-count=50`) regula las operaciones binarias en vuelo dentro del heap de `176 MB`, degradando por cola/espera controlada antes que causar terminación OOM (`D-01`, `D-02`). |
| Variables de entorno vacías (`""`) o no definidas | Expansión POSIX `${VAR:-default}` para JVM y sanitización (`unset` de variables vacías de Spring/aplicación) en el `ENTRYPOINT` antes de `exec java`, más inyección vía `String` con parseo defensivo (`blank`, no numérico o `<= 0` → default) en `UserSessionCache`, `RateLimitingService` y `PasswordResetService`, garantizan arranque seguro con el perfil `512 MB` tanto en Docker como en ejecución Java directa (`D-01`, `D-03`, `D-06`). |
| Escaneo masivo sobre endpoints de autenticación | Caffeine W-TinyLFU con `maximumSize=10.000` (`< 2 MB`) evicta claves aisladas antiguas preservando el bloqueo de atacantes activos, reforzado con `Scheduler.systemScheduler()` (`D-06`, `contracts/03`). |
| Terminación durante arranque o sin conexiones activas | `exec java` propaga `SIGTERM` al PID 1 y `server.shutdown: graceful` concluye de inmediato cuando no hay solicitudes en vuelo sin esperar el techo de `20 s` (`D-05`, `contracts/04`). |
| Optimización de arranque sin beneficio medible | Compuerta empírica en `FR-004` (`D-04`): si AppCDS (`application.jsa`) no aporta ganancia neta o introduce fragilidad bajo `0,1` vCPU, se retira y se conserva solo el layout extraído sin configuración muerta (`contracts/02`). |
| Clientes lentos / conexiones inactivas tras proxies reversos | `server.tomcat.connection-timeout: 15s` y `server.tomcat.keep-alive-timeout: 30s` (parametrizables) liberan sockets ociosos de forma determinista (`D-02`, `contracts/01`). |
| Compatibilidad con pruebas existentes de `017` y `028` | Se preservan intactos los enteros literales de `spring.datasource.hikari.*`, `server.compression.*`, `management.endpoints.web.exposure.include: health`, `show-details: when-authorized` y las firmas/constantes de las cachés de `028`; únicamente se actualizan los contratos obsoletos de `75 %` en `BackendDockerfileContractTest` y `verify-backend-image.sh` (`D-03`, `D-08`, `D-09`). |

---

## Project Structure

### Documentation (this feature)

```text
specs/029-backend-resource-efficiency/
├── spec.md                                           # Especificación funcional fuente de verdad (Approved)
├── plan.md                                           # Este archivo (/speckit-plan)
├── research.md                                       # Fase 0: decisiones D-01 a D-09
├── data-model.md                                     # Fase 1: 3 entidades operativas + inventario de cachés
├── quickstart.md                                     # Fase 1: guía de validación ejecutable US1–US5 / SC-001–SC-006
├── contracts/                                        # Fase 1: contratos de gobernanza e imagen
│   ├── 01-runtime-resource-governance-contract.md
│   ├── 02-packaged-image-contract.md
│   ├── 03-bounded-in-memory-structures-contract.md
│   └── 04-lifecycle-probes-and-shutdown-contract.md
└── tasks.md                                          # Fase 2 (/speckit-tasks — NO generado en este comando)
```

### Source Code (repository root — archivos alcanzados en implementación)

```text
README.md                                                                 # Sección operativa: perfiles 512 MB / 1–2 GB / 4+ GB + criterios multi-réplica (FR-009)
easyeat/
└── backend/
    ├── Dockerfile                                                        # jarmode=tools extract, AppCDS condicional, exec java PID 1, JVM 12-Factor 512 MB (FR-001, FR-003, FR-004, FR-005)
    ├── .env.example                                                      # Variables opcionales de dimensionamiento y límites con defaults 512 MB (FR-003, FR-009)
    └── src/
        ├── main/
        │   ├── java/com/easyeat/
        │   │   ├── EasyEatApplication.java                               # Excluir UserDetailsServiceAutoConfiguration (FR-007)
        │   │   ├── config/
        │   │   │   └── SecurityConfig.java                               # permitAll() explícito para /actuator/health/liveness y /actuator/health/readiness (FR-005)
        │   │   ├── auth/
        │   │   │   ├── cache/UserSessionCache.java                       # max-size parametrizable (default 2000) + Scheduler.systemScheduler() (FR-003, FR-006)
        │   │   │   ├── security/RateLimitingService.java                 # maximumSize=10000 parametrizable (email e IP) + Scheduler.systemScheduler() (FR-006)
        │   │   │   └── service/PasswordResetService.java                 # maximumSize=10000 parametrizable (cooldown) + Scheduler.systemScheduler() (FR-006)
        │   │   ├── catalog/
        │   │   │   └── cache/BrandingCache.java                          # Scheduler.systemScheduler() (FR-006)
        │   │   ├── operations/
        │   │   │   └── cache/OperatingScheduleCache.java                 # Scheduler.systemScheduler() (FR-006)
        │   │   └── profile/
        │   │       └── cache/DietaryTaxonomyCache.java                   # Scheduler.systemScheduler() (FR-006)
        │   └── resources/
        │       ├── application.yml                                       # Tomcat, graceful shutdown 20s, probes.enabled=true, task.execution, jmx/admin/format_sql=false, límites cachés/rate-limit (FR-002, FR-003, FR-005, FR-006, FR-007)
        │       ├── application-dev.yml                                   # Preservar hibernate.format_sql: true para desarrollo local (FR-007)
        │       └── application-local.yml                                 # Preservar hibernate.format_sql: true para desarrollo local (FR-007)
        └── test/
            ├── java/com/easyeat/
            │   ├── config/
            │   │   ├── BackendDockerfileContractTest.java                # Actualizar contrato de 017: gobernanza parametrizable, exec java, sin MaxRAMPercentage=75.0 (FR-009)
            │   │   ├── ActuatorHealthEndpointIntegrationTest.java        # Ampliar/complementar con liveness, readiness y no exposición de métricas (FR-005)
            │   │   └── BackendResourceGovernanceConfigurationTest.java   # Nuevo: Tomcat, timeouts 15s/30s, shutdown 20s, async queue/AbortPolicy, higiene productiva, overrides env (FR-002, FR-003, FR-005, FR-007)
            │   └── auth/
            │       ├── security/RateLimitingServiceTest.java             # Ampliar: saturación 50 000 orígenes <= 10.000, override env, purga proactiva TTL (FR-006, SC-005)
            │       ├── service/PasswordResetServiceTest.java             # Ampliar: saturación 50 000 orígenes <= 10.000, override env, purga proactiva TTL (FR-006, SC-005)
            │       └── cache/UserSessionCacheTest.java                   # Ampliar: override env max-size, guarda <= 0 y purga proactiva TTL (FR-003, FR-006)
            └── resources/scripts/
                └── verify-backend-image.sh                               # Actualizar sección 6 para validar modelo parametrizable, exec java, sin 75 % y overrides sin reconstruir (FR-009)
```

**Structure Decision**: Se preserva íntegramente la arquitectura de monolito modular existente en `easyeat/backend` sin crear nuevos módulos, paquetes raíz ni directorios documentales adicionales (`README.md` concentra la guía operativa de los 3 tiers y criterios multi-réplica conforme a la decisión A4 del 28/11/2026). No se modifica `easyeat/frontend`, `db/migration` ni ningún archivo de `specs/001`–`028`.

---

## Complexity Tracking

> Registro de las tres desviaciones/enmiendas explícitamente autorizadas y trazables bajo la constitución del proyecto (v2.1.1). No existen violaciones constitucionales sin justificar.

| Desviación / Enmienda autorizada | Justificación técnica y respaldo | Alternativa más simple descartada y razón |
|---|---|---|
| **Principio X — Ejecución single-tier (solo backend + empaquetado)** | Autorización humana explícita del responsable del proyecto registrada el 28/11/2026 (`spec.md §Cumplimiento constitucional de alcance`, sesión `grill-me` Q1). Los OOM (`>512 MB`) y arranques en frío (`205–226 s`) se originan exclusivamente en el contenedor JVM del backend; los 4 roles, rutas REST, esquemas JSON y frontend permanecen invariantes (`FR-008`). | Forzar cambios artificiales en `easyeat/frontend` violaría el Principio V (alcance acotado) y agregaría riesgo de regresión UI sin atacar ninguna causa raíz del incidente. |
| **Principios I y VII — Enmienda del contrato `Inv-Img-03` de Spec `017` (`MaxRAMPercentage=75.0` → gobernanza integral parametrizable)** | Evidencia empírica en `512 MB` sin swap demostró que `75 %` (`~384 MB`) más `~191–250 MB` de memoria auxiliar (con picos de compilación de `~53 MB`) provoca terminación OOM recurrente. Autorizado en Q1/Q4/Q5 del 28/11/2026 y trazado en `contracts/02-packaged-image-contract.md`, `BackendDockerfileContractTest` y `verify-backend-image.sh`. | Conservar `-XX:MaxRAMPercentage=75.0` en `Dockerfile` y en los tests de `017` perpetuaría la falla crítica de producción (`US1`) e impediría cumplir `SC-001` y `SC-002`. |
| **Development Workflow (`constitution.md:L174`) — Entrega de `US1`–`US5` en rama única `029-backend-resource-efficiency`** | Autorización humana explícita del responsable del proyecto registrada el 28/11/2026 (`grill-me` / `speckit-analyze` Q3). Mantiene consistencia con el historial de ramas por feature (`001`–`028`) y la cohesión del despliegue único del backend, asegurando trazabilidad y reversibilidad mediante commits atómicos por historia y fase. | Abrir 5 subramas y 5 Pull Requests secuenciales sobre los mismos dos archivos centrales (`Dockerfile` y `application.yml`) añadiría fricción de integración y conflictos innecesarios sin mejorar el aislamiento operativo. |
