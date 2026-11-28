# Guía de validación ejecutable: eficiencia de recursos, gobernanza de memoria y escalabilidad 12-Factor

**Feature**: `029-backend-resource-efficiency` | **Fecha**: 28/11/2026 | **Spec**: [spec.md](./spec.md)

Esta guía define los escenarios reproducibles para validar de extremo a extremo `US1`–`US5` y `SC-001`–`SC-006` sin versionar scripts permanentes de estrés ni jobs adicionales de CI (conforme a la aclaración vinculante del 28/11/2026). Para el detalle de variables, valores por defecto, tiers de referencia e invariantes contractuales, consultar:

- [Modelo de datos y entidades operativas](./data-model.md)
- [Contrato 01 — Configuración de runtime por tier](./contracts/01-runtime-resource-governance-contract.md)
- [Contrato 02 — Imagen embalada del backend](./contracts/02-packaged-image-contract.md)
- [Contrato 03 — Estructuras acotadas y purga proactiva](./contracts/03-bounded-in-memory-structures-contract.md)
- [Contrato 04 — Sondas de ciclo de vida, higiene y apagado ordenado](./contracts/04-lifecycle-probes-and-shutdown-contract.md)

---

## 1. Prerrequisitos

- **Docker Engine 24+** (o Docker Desktop) con soporte de límites estrictos de memoria, swap y CPU (`--memory=512m --memory-swap=512m --cpus=0.1`).
- **Java 21** y **Apache Maven 3.9+** para ejecutar la suite automatizada del backend (`mvn verify`).
- **Base de datos PostgreSQL 16** accesible (instancia local de `easyeat/backend/docker-compose.yml` o instancia Neon de prueba) poblada con platos y fotografías binarias de hasta `5 MB` para la verificación empírica de `US1` / `SC-001` / `SC-002`.
- **Herramientas CLI**: `curl`, `docker stats` / `docker inspect`, `sh` (o Git Bash / WSL en Windows).

---

## 2. Preparación y construcción única de la imagen

Construir una sola vez la imagen productiva del backend (la misma imagen se reutiliza sin reconstrucción en todas las validaciones `US1`–`US5`):

```bash
docker build -t easyeat-backend:029 easyeat/backend/
```

---

## 3. Escenarios de validación por historia de usuario

### Escenario US1 — Operación continua y sin reinicios bajo 512 MB (`SC-001`, `SC-002`)

**Objetivo**: Confirmar que el backend con sus defaults de `512 MB` (ver [Contrato 01](./contracts/01-runtime-resource-governance-contract.md)) opera en reposo `≤ 290 MB` y resiste ráfagas de `40` concurrentes (`800` solicitudes totales incluyendo fotografías de `5 MB`) con `0` reinicios y pico `≤ 430 MB`.

1. Iniciar el contenedor sin variables de dimensionamiento y con límite estricto de `512 MB` sin swap y `0,1` vCPU:
   ```bash
   docker run -d --name easyeat-be-512 \
     --memory=512m --memory-swap=512m --cpus=0.1 \
     -p 8080:8080 \
     -e SPRING_DATASOURCE_URL="jdbc:postgresql://host.docker.internal:5432/easyeat" \
     -e SPRING_DATASOURCE_USERNAME="easyeat" \
     -e SPRING_DATASOURCE_PASSWORD="easyeat_dev_password" \
     easyeat-backend:029
   ```
2. Esperar a que `GET http://localhost:8080/actuator/health/readiness` responda `200 OK` y medir memoria residente en reposo:
   ```bash
   docker stats --no-stream --format "{{.Name}} {{.MemUsage}} ({{.MemPerc}})" easyeat-be-512
   ```
3. Ejecutar la carga empírica de cierre: `800` solicitudes agrupadas en ráfagas de `40` peticiones concurrentes combinando `/api/v1/profile/me`, catálogo, disponibilidad, branding, horarios y descargas simultáneas de `/api/v1/dishes/{id}/photo` (fotografías de `5 MB`), muestreando `docker stats` durante la ejecución y 60 segundos después de concluir la ráfaga.
4. Verificar estado del contenedor y reinicios:
   ```bash
   docker inspect --format="OOMKilled={{.State.OOMKilled}} RestartCount={{.RestartCount}} Status={{.State.Status}}" easyeat-be-512
   ```

**Resultados esperados (`SC-001`, `SC-002`)**:
- Reposo post-arranque: `≤ 290 MB` (`≤ 57 %` de `512 MB`).
- Ráfaga de `800` solicitudes en lotes de `40` concurrentes: `100 %` de respuestas exitosas (degradación controlada por cola/espera antes que terminación), `OOMKilled=false`, `RestartCount=0`.
- Pico residente medido: `≤ 430 MB` (`≥ 80 MB` de margen operativo libre).
- Post-ráfaga: la memoria residente se estabiliza y devuelve memoria libre en lugar de retener expansiones crecientes.

---

### Escenario US2 — Escalabilidad 12-Factor sin reconstruir la imagen (`SC-003`)

**Objetivo**: Comprobar que la misma imagen `easyeat-backend:029` aplica defaults seguros sin variables (y ante variables vacías `""`) y adopta íntegramente un perfil de instancia mayor al inyectar variables de entorno ([Contrato 01 §3](./contracts/01-runtime-resource-governance-contract.md)).

1. **Ejecución A (sin variables y con variables vacías `""` en JVM y Spring)**:
   ```bash
   docker run -d --name easyeat-be-default \
     -e JVM_MAX_HEAP="" \
     -e JVM_TIERED_STOP_AT_LEVEL="" \
     -e SERVER_TOMCAT_THREADS_MAX="" \
     -e APP_CACHE_USER_SESSION_MAX_SIZE="" \
     -e SPRING_DATASOURCE_URL="jdbc:postgresql://host.docker.internal:5432/easyeat" \
     -e SPRING_DATASOURCE_USERNAME="easyeat" \
     -e SPRING_DATASOURCE_PASSWORD="easyeat_dev_password" \
     easyeat-backend:029

   docker exec easyeat-be-default ps -o pid,user,args
   ```
2. **Ejecución B (misma imagen con perfil Tier 2 `1–2 GB` o Tier 3 `4+ GB`)**:
   ```bash
   docker run -d --name easyeat-be-tier2 \
     -e JVM_MIN_HEAP=256m \
     -e JVM_MAX_HEAP=1024m \
     -e JVM_MAX_METASPACE=192m \
     -e JVM_CODE_CACHE=128m \
     -e JVM_DIRECT_MEMORY=128m \
     -e JVM_THREAD_STACK=512k \
     -e JVM_GC_OPTS="-XX:+UseG1GC" \
     -e JVM_TIERED_STOP_AT_LEVEL=4 \
     -e SERVER_TOMCAT_THREADS_MAX=60 \
     -e SERVER_TOMCAT_THREADS_MIN_SPARE=10 \
     -e SERVER_TOMCAT_MAX_CONNECTIONS=400 \
     -e SERVER_TOMCAT_ACCEPT_COUNT=100 \
     -e SPRING_TASK_EXECUTION_POOL_CORE_SIZE=4 \
     -e SPRING_TASK_EXECUTION_POOL_MAX_SIZE=8 \
     -e SPRING_TASK_EXECUTION_POOL_QUEUE_CAPACITY=200 \
     -e SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE=15 \
     -e SPRING_DATASOURCE_HIKARI_MINIMUM_IDLE=10 \
     -e APP_CACHE_USER_SESSION_MAX_SIZE=10000 \
     -e SPRING_DATASOURCE_URL="jdbc:postgresql://host.docker.internal:5432/easyeat" \
     -e SPRING_DATASOURCE_USERNAME="easyeat" \
     -e SPRING_DATASOURCE_PASSWORD="easyeat_dev_password" \
     easyeat-backend:029

   docker exec easyeat-be-tier2 ps -o pid,user,args
   ```

**Resultados esperados (`SC-003`)**:
- En Ejecución A: `PID 1` es `java` corriendo como `easyeat` con `-XX:+UseContainerSupport`, `-XX:+UseSerialGC`, `-Xms64m`, `-Xmx176m`, `-XX:MaxMetaspaceSize=112m`, `-XX:ReservedCodeCacheSize=32m`, `-XX:MaxDirectMemorySize=32m`, `-Xss256k`, `-XX:TieredStopAtLevel=1` (sin fallo ante variables vacías).
- En Ejecución B (sin reconstrucción): `PID 1` refleja `-XX:+UseG1GC`, `-Xms256m`, `-Xmx1024m`, `-XX:TieredStopAtLevel=4` y los valores de Tomcat, ejecutor `@Async`, HikariCP (`15`/`10`) y `UserSessionCache` (`10000`) se aplican en el contexto Spring.

---

### Escenario US3 — Arranque en frío optimizado, sondas y apagado ordenado (`SC-004`)

**Objetivo**: Medir la reducción del arranque en frío bajo `0,1` vCPU / `512 MB` frente a la línea base local medida en el mismo host (`T002`, referencia histórica en Render Free: `205–226 s`), verificar sondas sin exposición de métricas públicas y comprobar el drenaje limpio ante `SIGTERM` ([Contrato 04](./contracts/04-lifecycle-probes-and-shutdown-contract.md)).

1. **Medición de arranque en frío** en contenedor restringido a `--cpus=0.1 --memory=512m --memory-swap=512m`: registrar el tiempo desde `docker run` hasta `"Started EasyEatApplication in ... seconds"` y respuesta `200 OK` en `/actuator/health/readiness`. Comparar *apples-to-apples* contra la línea base local sin optimizar medida en `T002` en el mismo host y aplicar la compuerta de evidencia de `FR-004` para decidir conservación de AppCDS (conservar únicamente si completa limpio en build y aporta `≥ 10 %` adicional sobre `extract` solo o alcanza `≥ 35 %` total sin degradar `≤ 290 MB` ni overrides de Tier 2/3).
2. **Verificación de sondas y superficie pública**:
   ```bash
   curl -i http://localhost:8080/actuator/health
   curl -i http://localhost:8080/actuator/health/liveness
   curl -i http://localhost:8080/actuator/health/readiness
   curl -i http://localhost:8080/actuator/metrics
   ```
3. **Verificación de apagado ordenado bajo tráfico activo y en reposo**:
   - Con solicitudes HTTP activas en vuelo, ejecutar `docker stop --time=25 easyeat-be-512` y medir el tiempo hasta terminación, inspeccionando `docker logs easyeat-be-512` y `docker inspect --format='{{.State.ExitCode}}' easyeat-be-512`.
   - Repetir `docker stop --time=25` en reposo sin tráfico activo para verificar cierre rápido sin agotar los `20 s` (`Edge Case 4`).

**Resultados esperados (`SC-004`)**:
- Arranque en frío reducido `≥ 20 %` respecto de la línea base local `T002` (`≥ 35 %` total o `≥ 10 %` adicional sobre `extract` si AppCDS supera la evaluación empírica) manteniendo reposo `≤ 290 MB`.
- `/actuator/health`, `/actuator/health/liveness` y `/actuator/health/readiness` devuelven `200 OK` `{"status":"UP"}` sin JWT ni detalles internos (`components`, `db`, `diskSpace`); `/actuator/metrics` no queda expuesto públicamente (`401`/`404`).
- Ante `SIGTERM`: `readiness` conmuta a `503 OUT_OF_SERVICE`, el `100 %` de las solicitudes aceptadas finaliza con respuesta válida, HikariCP cierra limpiamente y el contenedor sale con `ExitCode=0` en `< 20` segundos (y en pocos segundos cuando está en reposo).

---

### Escenario US4 — Higiene operativa SaaS y acotamiento de estructuras en memoria (`SC-005`)

**Objetivo**: Verificar ausencia de contraseñas temporales generadas en arranque productivo, tope `≤ 10.000` bajo `50 000` orígenes distintos, purga proactiva por TTL y rechazo/acotamiento de cola `@Async` ([Contrato 03](./contracts/03-bounded-in-memory-structures-contract.md) y [Contrato 04 §3](./contracts/04-lifecycle-probes-and-shutdown-contract.md)).

1. **Inspección de logs de arranque productivo**:
   ```bash
   docker logs easyeat-be-512 | grep -i "Using generated security password" || echo "OK: 0 contraseñas temporales"
   ```
2. **Pruebas automatizadas de saturación, purga proactiva y cola `@Async`**:
   ```bash
   cd easyeat/backend
   mvn test -Dtest="RateLimitingServiceTest,PasswordResetServiceTest,UserSessionCacheTest,BrandingCacheTest,OperatingScheduleCacheTest,DietaryTaxonomyCacheTest,BackendResourceGovernanceConfigurationTest"
   ```

**Resultados esperados (`SC-005`)**:
- `0` advertencias de contraseña temporal generada y ausencia de `InMemoryUserDetailsManager` en contexto productivo.
- `spring.jmx.enabled=false`, `spring.application.admin.enabled=false` y `hibernate.format_sql=false` en `application.yml` (`format_sql=true` preservado en `application-dev.yml` y `application-local.yml`).
- Al inyectar `50 000` correos e IPs distintos en `RateLimitingService` y `50 000` correos en `PasswordResetService`, el tamaño retenido es estrictamente `≤ 10.000` por estructura y se purga proactivamente al expirar su TTL.
- Al saturar la capacidad máxima de la cola del ejecutor `@Async` (`50` por defecto), el exceso se rechaza explícitamente sin crecimiento ilimitado.

---

### Escenario US5 — Coherencia contractual con Spec 017, cero regresiones y guía de escalado (`SC-006`)

**Objetivo**: Certificar `100 %` de pruebas del backend en verde, contrato de imagen actualizado y guía de los tres tiers + multi-réplica publicada en `README.md` ([Contrato 02](./contracts/02-packaged-image-contract.md)).

1. **Suite completa del backend (unitarias, contrato, integración y cobertura JaCoCo ≥ 80 %)**:
   ```bash
   cd easyeat/backend
   mvn verify
   ```
2. **Verificación contractual de la imagen Docker actualizada**:
   ```bash
   sh easyeat/backend/src/test/resources/scripts/verify-backend-image.sh easyeat-backend:029 easyeat/backend/Dockerfile
   ```
3. **Verificación documental**: revisar en `README.md` y `easyeat/backend/.env.example` los perfiles completos para `512 MB`, `1–2 GB` y `4+ GB` junto con los criterios multi-réplica.

**Resultados esperados (`SC-006`)**:
- `mvn verify` finaliza en verde al `100 %` (incluyendo `BackendDockerfileContractTest`, `BackendDockerignoreTest`, `NeonDataSourceConfigurationTest`, `NeonDataSourceConfigurationYamlTest`, `ActuatorHealthEndpointConfigurationYamlTest`, `ActuatorHealthEndpointIntegrationTest`, `HttpTransportOptimizationTest` y toda la suite funcional de `001`–`028`).
- `verify-backend-image.sh` finaliza con exit code `0` confirmando `easyeat`, `0` archivos `.java`, ausencia de `mvn`, `exec java`, `-XX:+UseContainerSupport`, ausencia de `-XX:MaxRAMPercentage=75.0` y sobreescritura efectiva por env.

---

## 4. Resumen de resultados medibles esperados (`SC-001` a `SC-006`)

| Criterio | Meta verificable | Evidencia requerida |
|---|---|---|
| **SC-001** | `800` solicitudes en ráfagas de `40` concurrentes (con fotos de `5 MB`) en `512 MB` sin swap | `100 %` éxito, `0` OOM, `0` reinicios |
| **SC-002** | Consumo residente en `512 MB` sin swap | Reposo `≤ 290 MB` (`≤ 57 %`), pico `≤ 430 MB`, margen libre `≥ 80 MB` |
| **SC-003** | Reconfiguración 12-Factor en la misma imagen | `100 %` de parámetros de JVM, compilación, Tomcat, `@Async`, HikariCP y sesiones sobreescribibles sin reconstruir |
| **SC-004** | Arranque en frío en `0,1` vCPU / `512 MB` + sondas + shutdown | Mejora `≥ 20 %` (`≥ 35 %` con AppCDS si pasa compuerta empírica), `liveness`/`readiness` consistentes, drenaje `100 %` y exit `0` en `< 20 s` |
| **SC-005** | Higiene productiva + saturación de memoria y cola | `0` passwords temporales en logs; `≤ 10.000` entradas retenidas ante `50 000` orígenes; purga proactiva por TTL; cola `@Async` acotada |
| **SC-006** | Integridad total y no regresión | `100 %` de `mvn verify` y `verify-backend-image.sh` en verde sin degradar Spec `028` |

---

## 5. Línea base empírica registrada (T002 — 28/11/2026)

Medición ejecutada en el host local (Docker Engine `29.5.3`, Windows/Docker Desktop) sobre la imagen sin optimizar `easyeat-backend:029-baseline` construida desde `easyeat/backend/Dockerfile` (`-XX:MaxRAMPercentage=75.0`, fat JAR sin extraer), conectada a `postgres:16-alpine` bajo restricción estricta `--cpus=0.1 --memory=512m --memory-swap=512m`:

| Métrica de línea base (`T002`) | Valor medido | Referencia / meta posterior (`SC-002`, `SC-004`, `SC-005`) |
|---|---|---|
| Tiempo *wall-clock* (`docker run` → `GET /actuator/health` `200 OK`) | `527.72 s` | Referencia *apples-to-apples* para compuerta `T028` (`≥ 20 %` mejora = `≤ 422.18 s`; `≥ 35 %` = `≤ 343.02 s`) |
| Log Spring Boot (`Started EasyEatApplication`) | `489.963 s` (`process running for 515.389 s`) | Referencia histórica en Render Free: `205–226 s` |
| Memoria residente en reposo post-arranque (`docker stats`) | `320.7 MiB / 512 MiB` (`62.63 %`) | Meta `SC-002`: `≤ 290 MB` (`≤ 57 %`) |
| Advertencias `"Using generated security password"` en logs | `1` | Meta `SC-005`: `0` |
| Estado del contenedor en reposo | `OOMKilled=false`, `RestartCount=0`, `Status=running` | — |

---

## 6. Compuerta empírica de arranque en frío, sondas y apagado ordenado (T028 — 28/11/2026)

Medición *apples-to-apples* ejecutada en el mismo host local (Docker Engine `29.5.3`, Windows/Docker Desktop) bajo `--cpus=0.1 --memory=512m --memory-swap=512m` contra `postgres:16-alpine`, comparando `jarmode=tools extract` (`-Xshare:off`) frente a `extract + AppCDS` (`-Xshare:auto -XX:SharedArchiveFile=/app/application.jsa`) y la línea base `T002`:

| Variante medida (`T028`) | *Wall-clock* (`docker run` → `readiness 200`) | Mejora vs `T002` (`527.72 s`) | Mejora adicional vs `extract` | Log Spring Boot (`Started EasyEatApplication`) | Memoria en reposo (`docker stats`) | Apagado `SIGTERM` (`docker stop --time=25`) |
|---|---|---|---|---|---|---|
| Línea base (`T002`, fat JAR, `75 %`) | `527.72 s` | — | — | `489.963 s` | `320.7 MiB / 512 MiB` (`62.63 %`) | — |
| `extract` solo (`-Xshare:off`) | `273.34 s` | **-48.20 %** | — | `258.378 s` | `276.0 MiB / 512 MiB` (`53.90 %`) | `1.00 s` (en reposo, `ExitCode=143`) |
| `extract + AppCDS` (defaults `029`) | `189.41 s` | **-64.11 %** | **-30.71 %** | `179.386 s` | `238.4 MiB / 512 MiB` (`46.55 %`) | `1.19 s` (con tráfico activo, `Graceful shutdown complete`, `ExitCode=143`) |

Verificaciones adicionales de `T028`:
- **Sondas y superficie pública**: `GET /actuator/health` (`200`), `GET /actuator/health/liveness` (`200`), `GET /actuator/health/readiness` (`200`) y `GET /actuator/metrics` (`401`, no expuesto públicamente).
- **Compatibilidad de overrides Tier 2**: la misma imagen arrancó en `13.71 s` como `PID 1` (`easyeat`) con `-XX:+UseG1GC -Xms256m -Xmx1024m -XX:TieredStopAtLevel=4` y `-Xshare:auto` sin fallar ni requerir reconstrucción.
- **Decisión de compuerta (`FR-004` / `SC-004`)**: **SE CONSERVA AppCDS** (`/app/application.jsa` + `JVM_CDS_OPTS` con `-Xshare:auto`), al superar ampliamente el umbral (`-64.11 %` total vs `T002`, `-30.71 %` adicional sobre `extract` y reducción adicional de `37.6 MiB` en reposo hasta `238.4 MiB`, `46.55 %` de `512 MiB`).

---

## 7. Validación empírica de cierre integral (T045 — 28/11/2026)

Validación ejecutada en el host local (Docker Engine `29.5.3`, Windows/Docker Desktop) sobre la imagen final `easyeat-backend:029` bajo restricción estricta `--memory=512m --memory-swap=512m --cpus=0.1` contra una instancia efímera limpia de `postgres:16-alpine` (sin scripts temporales versionados en el repositorio):

| Criterio | Métrica medida (`T045`) | Umbral requerido | Estado |
|---|---|---|---|
| **SC-001** | `800 / 800` solicitudes `200 OK` (`20` ráfagas × `40` concurrentes, incluyendo descargas de fotografía de `5 MB` en `/api/v1/dishes/{id}/photo`) en `290.87 s`; `OOMKilled=false`, `RestartCount=0`, `Status=running` | `100 %` éxito, `0` OOM, `0` reinicios | APROBADO |
| **SC-002** | Reposo: `236.1 MiB / 512 MiB` (`46.12 %`); pico bajo ráfaga: `345.0 MiB / 512 MiB` (`67.39 %`); margen libre: `167.0 MiB`; estabilización a `60 s` post-ráfaga: `314.0 MiB` (`61.33 %`) | Reposo `≤ 290 MB`, pico `≤ 430 MB`, margen `≥ 80 MB` | APROBADO |
| **SC-003** | Misma imagen `easyeat-backend:029` verificada con variables vacías (`""` → fallback seguro `SerialGC`, `Xms64m`/`Xmx176m`, `TieredStopAtLevel=1`) y con perfil Tier 2 (`G1GC`, `Xms256m`/`Xmx1024m`, `MaxMetaspaceSize=192m`, `ReservedCodeCacheSize=128m`, `MaxDirectMemorySize=128m`, `Xss512k`, `TieredStopAtLevel=4`) corriendo como `PID 1` (`easyeat`) | `100 %` parametrizable sin reconstrucción | APROBADO |
| **SC-004** | Arranque en frío *wall-clock*: `242.34 s` (`Started EasyEatApplication in 224.567 s`, **-54.08 %** vs línea base `T002` de `527.72 s`); sondas `health`/`liveness`/`readiness` `200 OK` y `/actuator/metrics` `401`; apagado `SIGTERM` (`docker stop --time=25`) en `1.46 s` con `Graceful shutdown complete` | Mejora `≥ 35 %` con AppCDS, sondas públicas sin métricas, apagado `< 20 s` | APROBADO |
| **SC-005** | `0` advertencias `"Using generated security password"` en logs de arranque productivo (complementado por suite automatizada `T044`: `1900` tests en verde y cobertura JaCoCo aprobada) | `0` contraseñas temporales en logs | APROBADO |
