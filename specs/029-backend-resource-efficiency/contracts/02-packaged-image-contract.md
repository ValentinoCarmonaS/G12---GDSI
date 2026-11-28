# Contrato 02 — Imagen embalada del backend (enmienda a Spec 017)

**Scope**: Empaquetado Docker del backend (`easyeat/backend/Dockerfile`, `easyeat/backend/.dockerignore`), pruebas contractuales (`BackendDockerfileContractTest.java`) y script de verificación de imagen (`easyeat/backend/src/test/resources/scripts/verify-backend-image.sh`).  
**Enmienda trazable**: Reemplaza el requisito obsoleto de techo de memoria dinámica `-XX:MaxRAMPercentage=75.0` definido en `specs/017-render-deploy-docker/contracts/01-backend-image-contract.md` (`Inv-Img-03`), preservando todas las demás garantías de seguridad y aislamiento de Spec `017`.  
**Trazabilidad**: `FR-001`, `FR-003`, `FR-004`, `FR-005`, `FR-007`, `FR-008`, `FR-009` | `US1`, `US2`, `US3`, `US5` | `SC-001`, `SC-002`, `SC-003`, `SC-004`, `SC-006`.

---

## 1. Propiedades obligatorias de la imagen

### 1.1. Etapas de construcción y ejecución (preservadas de Spec `017`)
- **Etapa 1 (`builder`)**:
  - Imagen base: `maven:3.9.9-eclipse-temurin-21-alpine`.
  - Compilación: `mvn clean package -DskipTests -Djacoco.skip=true` (o equivalente con caché de dependencias).
  - Preparación del artefacto (`FR-004`): extracción del artefacto Spring Boot 3.3 mediante `java -Djarmode=tools -jar /workspace/target/*.jar extract --destination /workspace/extracted` produciendo `/workspace/extracted/*.jar` (renombrado al copiar como `/app/app.jar`) y dependencias descomprimidas `/workspace/extracted/lib/*.jar` (copiadas a `/app/lib/`).
- **Etapa 2 (`runtime`)**:
  - Imagen base: `eclipse-temurin:21-jre-alpine`.
  - Identidad de sistema: grupo `easyeat` y usuario no privilegiado `easyeat` (`addgroup -S easyeat && adduser -S easyeat -G easyeat`), conmutado mediante `USER easyeat`.
  - Directorio de trabajo: `/app`, propiedad `easyeat:easyeat`.
  - Contenido copiado: exclusivamente el artefacto extraído (`/app/app.jar` y `/app/lib/`) y, únicamente si supera la compuerta empírica de `FR-004`/`SC-004`, el archivo AppCDS generado en la etapa de runtime (`/app/application.jsa`, con propietario `easyeat:easyeat`) mediante entrenamiento sin conexión JDBC real (`--spring.flyway.enabled=false`, `--spring.jpa.hibernate.ddl-auto=none`, `--spring.datasource.hikari.initialization-fail-timeout=-1`, `--spring.jpa.database=POSTGRESQL`, `--spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.PostgreSQLDialect`, `--spring.sql.init.mode=never`, `-Dspring.context.exit=onRefresh`).
  - Puerto documentado: `EXPOSE 8080`.

### 1.2. Arranque, propagación de señales y gobernanza de memoria (nuevas garantías Spec `029`)
- **Propagación directa de `SIGTERM` (`FR-005`)**: El `ENTRYPOINT` debe sanitizar (`unset`) las variables vacías de gobernanza de Spring/aplicación y luego iniciar la JVM mediante `exec java ...` para garantizar que `java` ejecute como `PID 1` y reciba directamente las señales de terminación del orquestador.
- **Detección de contenedor**: Debe declarar explícitamente `-XX:+UseContainerSupport` y `-XX:+ExitOnOutOfMemoryError`.
- **Prohibición de regresión al 75 %**: El `Dockerfile` y el `ENTRYPOINT` **NO** deben contener `-XX:MaxRAMPercentage=75.0`.
- **Defaults parametrizables para `512 MB`**: Todos los presupuestos definidos en el [Contrato 01](./01-runtime-resource-governance-contract.md) deben inyectarse con expansión POSIX `${VAR:-default}` (`JVM_MIN_HEAP=64m`, `JVM_MAX_HEAP=176m`, `JVM_MAX_METASPACE=112m`, `JVM_CODE_CACHE=32m`, `JVM_DIRECT_MEMORY=32m`, `JVM_THREAD_STACK=256k`, `JVM_GC_OPTS=-XX:+UseSerialGC`, `JVM_HEAP_FREE_OPTS=-XX:MinHeapFreeRatio=20 -XX:MaxHeapFreeRatio=40`, `JVM_TIERED_STOP_AT_LEVEL=1`, `JVM_CDS_OPTS`, `JVM_EXTRA_OPTS`).
- **Degradación limpia de AppCDS**: Si se incluye `/app/application.jsa`, debe cargarse con `-Xshare:auto` (nunca `-Xshare:on`) para que la sobreescritura de GC o memoria en tiers pagos nunca impida el arranque. Se conserva únicamente si el entrenamiento completa limpio en build y la medición en `0,1` vCPU y `512 MB` contra la línea base local demuestra `≥ 10 %` de mejora adicional sobre `extract` solo (o `≥ 35 %` total) manteniendo reposo `≤ 290 MB` y compatibilidad con overrides Tier 2/3; en caso contrario, se retira la generación de `.jsa` y `JVM_CDS_OPTS` sin dejar configuración muerta (**Edge Case 5**).

---

## 2. Invariantes del contrato

1. **Inv-Img-01 (Aislamiento de runtime — preservado de `017`)**: `0` archivos `.java`, ausencia de `mvn` y `.m2`, ausencia de scripts `.sh` de desarrollo en la imagen final.
2. **Inv-Img-02 (Menor privilegio — preservado de `017`)**: `whoami` en el contenedor responde exactamente `easyeat` (`UID != 0`).
3. **Inv-Img-03-v2 (Gobernanza acotada y parametrizable — enmienda de `029` sobre `017`)**: La JVM lee límites de cgroups (`-XX:+UseContainerSupport`), inicia por defecto dentro del presupuesto integral de `512 MB` (reposo `≤ 290 MB`, pico `≤ 430 MB` bajo `SC-001`/`SC-002`) y permite sobreescribir todos sus límites mediante variables de entorno sobre la misma imagen sin reconstrucción. Variables ausentes o vacías (`""`) conservan los defaults seguros.
4. **Inv-Img-04 (Higiene de contexto — preservado de `017`)**: `easyeat/backend/.dockerignore` continúa excluyendo `target/`, `.git/`, `.idea/`, `.env*`.
5. **Inv-Img-05 (Señales y apagado limpio — nuevo en `029`)**: `java` corre como `PID 1` vía `exec java`, integrando `SIGTERM` con `server.shutdown: graceful` (`20 s` por defecto) y sin exponer métricas internas públicas.

---

## 3. Verificaciones contractuales actualizadas (`FR-009`, `US5`, `SC-006`)

Los artefactos heredados de verificación se actualizan en la fase de implementación para validar este contrato:

| Artefacto de verificación | Aserciones preservadas de `017` | Aserciones enmendadas/nuevas de `029` |
|---|---|---|
| `BackendDockerfileContractTest.java` | Existencia de `Dockerfile`, etapa `maven:3.9.9-eclipse-temurin-21-alpine`, `mvn package -DskipTests`, etapa `eclipse-temurin:21-jre-alpine`, `adduser ... easyeat`, `USER easyeat`, artefacto `/app/app.jar`. | Presencia de `-XX:+UseContainerSupport`, `exec java`, defaults parametrizables (`JVM_MAX_HEAP`, `JVM_MAX_METASPACE`, `JVM_CODE_CACHE`, `JVM_DIRECT_MEMORY`, `JVM_THREAD_STACK`, `JVM_TIERED_STOP_AT_LEVEL`, `JVM_GC_OPTS`), preparación `jarmode=tools` y **ausencia explícita** de `-XX:MaxRAMPercentage=75.0`. |
| `BackendDockerignoreTest.java` | Exclusión de `target/`, `.git/`, `.idea/`, `.env*`. | Sin cambios (preservado íntegro). |
| `verify-backend-image.sh` | Verificación en imagen construida de `whoami == easyeat`, `0` archivos `.java`, ausencia de `mvn` y bases declaradas. | Inspección del `ENTRYPOINT` para confirmar `exec java`, `-XX:+UseContainerSupport`, variables parametrizables y ausencia de `MaxRAMPercentage=75.0`; verificación de que los overrides por env (ej. `JVM_MAX_HEAP=1024m`, `JVM_TIERED_STOP_AT_LEVEL=4`) se reflejan en el comando efectivo sin reconstruir. |

> **Nota sobre compuerta de estrés**: Conforme a la aclaración vinculante del 28/11/2026, no se versiona un script permanente de estrés ni un job adicional de CI; la validación de `SC-001` y `SC-002` se ejecuta de forma reproducible durante el cierre de la especificación siguiendo [quickstart.md](../quickstart.md).
