# Investigación y decisiones técnicas: eficiencia de recursos, gobernanza de memoria y escalabilidad 12-Factor del backend

**Feature**: `029-backend-resource-efficiency` | **Fecha**: 28/11/2026 | **Spec**: [spec.md](./spec.md)

Este documento resuelve todas las incógnitas técnicas del plan de implementación a partir de la auditoría directa del repositorio (`easyeat/backend`) y las aclaraciones vinculantes del 28/11/2026. Cada decisión aplica el formato `Decision / Rationale / Alternatives considered` sin proponer dependencias nuevas ni infraestructura externa paga.

---

## D-01 — Gobernanza integral de memoria JVM por defecto para 512 MB y mecanismo 12-Factor en `Dockerfile`

- **Decision**: Reemplazar el comando fijo `ENTRYPOINT ["java", "-XX:+UseContainerSupport", "-XX:MaxRAMPercentage=75.0", "-jar", "/app/app.jar"]` por una invocación `ENTRYPOINT ["sh", "-c", "exec java ..."]` que ensambla presupuestos explícitos y coordinados para el perfil por defecto de `512 MB` (`0,1` vCPU) mediante expansión POSIX `${VAR:-default}` sobre variables granulares:
  - Detección de cgroups y fallo limpio ante OOM interno: `-XX:+UseContainerSupport -XX:+ExitOnOutOfMemoryError`
  - Recolector de basura (`JVM_GC_OPTS`): `-XX:+UseSerialGC`
  - Memoria dinámica principal (`JVM_MIN_HEAP`, `JVM_MAX_HEAP`): `-Xms64m -Xmx176m`
  - Devolución de memoria dinámica tras ráfagas (`JVM_HEAP_FREE_OPTS`): `-XX:MinHeapFreeRatio=20 -XX:MaxHeapFreeRatio=40`
  - Áreas auxiliares acotadas (`JVM_MAX_METASPACE`, `JVM_CODE_CACHE`, `JVM_DIRECT_MEMORY`, `JVM_THREAD_STACK`): `-XX:MaxMetaspaceSize=112m -XX:ReservedCodeCacheSize=32m -XX:MaxDirectMemorySize=32m -Xss256k`
  - Perfil restrictivo de compilación JIT (`JVM_TIERED_STOP_AT_LEVEL`): `-XX:TieredStopAtLevel=1` (nivel `1` en `512 MB`; nivel `4` en tiers pagos para reactivar C2 completo)
  - Carga de archivo CDS condicional (`JVM_CDS_OPTS`, ver D-04) y extensión libre (`JVM_EXTRA_OPTS`, vacío por defecto).

- **Rationale**:
  - Atiende directamente **FR-001**, **FR-003**, **US1**, **US2**, **SC-001**, **SC-002** y la aclaración vinculante **Q4** del 28/11/2026.
  - La causa raíz empírica demostró que el techo anterior del `75 %` (`~384 MB` en un contenedor de `512 MB`) asumía erróneamente `128 MB` para áreas auxiliares, cuando estas consumían `~191 MB` en reposo y `~220–250 MB` bajo carga con picos de compilación C2 de `~53 MB`.
  - Combinar `-XX:TieredStopAtLevel=1` (ahorra `~40–65 MB` y elimina los picos de `~53 MB`) con `-XX:+UseSerialGC` (elimina estructuras nativas de G1GC como *remembered sets* e hilos de marcado concurrente que además compiten por CPU en `0,1` vCPU) reduce el consumo no-heap en reposo al entorno de `~115–135 MB`. Sumado a `-Xms64m -Xmx176m`, el consumo residente en reposo queda muy por debajo de `290 MB` (`≤ 57 %` del límite) y el pico bajo ráfagas de `40` solicitudes concurrentes con fotografías de `5 MB` se mantiene por debajo de `430 MB`, preservando al menos `80 MB` de margen libre (**SC-002**).
  - `-XX:MinHeapFreeRatio=20 -XX:MaxHeapFreeRatio=40` junto con `SerialGC` garantiza que, tras descender una ráfaga, el recolector compacte y devuelva memoria comprometida al sistema operativo en lugar de retener expansiones crecientes (**US1, escenario 3**).
  - La expansión POSIX `${VAR:-default}` resuelve el **Edge Case de variables vacías o no definidas** para la JVM, y el mismo `ENTRYPOINT` ejecuta `unset` sobre las variables de gobernanza de Spring/aplicación (`SERVER_TOMCAT_*`, `SERVER_SHUTDOWN_TIMEOUT`, `SPRING_TASK_EXECUTION_*`, `SPRING_DATASOURCE_HIKARI_*`, `APP_CACHE_*`, `APP_SECURITY_*`) cuando llegan con valor vacío (`""`) antes de `exec java`, evitando que `${VAR:default}` de Spring Boot resuelva a `""` y aborte el arranque con error de conversión de tipo. Usar `JVM_TIERED_STOP_AT_LEVEL` numérico (`1` por defecto, `4` en instancias pagas) evita la ambigüedad de intentar vaciar una bandera por variable vacía.
  - `exec java` sustituye el proceso shell para que `java` conserve `PID 1` y reciba `SIGTERM` directamente (**FR-005**), sin añadir archivos `.sh` adicionales al contenedor (**Inv-Img-01** de Spec `017`, Principio IV).

- **Alternatives considered**:
  - *Mantener `-XX:MaxRAMPercentage` con un porcentaje menor (ej. `35.0`)*: descartado porque no acota metaspace, caché de código, memoria directa ni pilas de hilos, ni permite ajustar cada área de forma independiente al migrar a tiers mayores.
  - *Usar `ENV JAVA_TOOL_OPTIONS` con `ENTRYPOINT ["java", ...]`*: descartado porque si una plataforma define `JAVA_TOOL_OPTIONS=""` borra todas las protecciones de memoria (viola el Edge Case de variable vacía), y obliga al operador a duplicar toda la cadena de banderas para modificar un solo parámetro.
  - *Mantener `G1GC` por defecto en `512 MB`*: descartado porque en `0,1` vCPU y `512 MB` consume más memoria nativa y genera contención de hilos; se reserva para tiers de `1–2 GB` y `4+ GB` con múltiples núcleos mediante `JVM_GC_OPTS=-XX:+UseG1GC`.
  - *Fijar `-Xmx192m` en lugar de `-Xmx176m`*: evaluado y reservado como ajuste secundario solo si la validación empírica de `SC-001` revelara presión de heap; `176 MB` con concurrencia regulada a `20` hilos da mayor margen de seguridad contra el techo físico de `512 MB`.

---

## D-02 — Regulación de concurrencia HTTP (Tomcat), timeouts de socket y ejecutor asíncrono (`@Async`)

- **Decision**: Configurar en `easyeat/backend/src/main/resources/application.yml` límites acotados por defecto para `512 MB`, todos sobreescribibles mediante variables de entorno:
  - **Servidor web (Tomcat)** — preservando `server.port: ${PORT:8080}`, `server.forward-headers-strategy: native`, `server.compression.*` y `server.tomcat.remoteip.internal-proxies`:
    - `server.tomcat.threads.max`: `${SERVER_TOMCAT_THREADS_MAX:20}`
    - `server.tomcat.threads.min-spare`: `${SERVER_TOMCAT_THREADS_MIN_SPARE:4}`
    - `server.tomcat.max-connections`: `${SERVER_TOMCAT_MAX_CONNECTIONS:100}`
    - `server.tomcat.accept-count`: `${SERVER_TOMCAT_ACCEPT_COUNT:50}`
    - `server.tomcat.connection-timeout`: `${SERVER_TOMCAT_CONNECTION_TIMEOUT:15s}`
    - `server.tomcat.keep-alive-timeout`: `${SERVER_TOMCAT_KEEP_ALIVE_TIMEOUT:30s}`
  - **Ejecutor de tareas en segundo plano (`spring.task.execution.*`)** — usado por `@EnableAsync` en `EasyEatApplication` (`EmailService`, `SmtpEmailSender`, `OrderPaymentEventListener`, `OrderReceiptEmailService`):
    - `spring.task.execution.pool.core-size`: `${SPRING_TASK_EXECUTION_POOL_CORE_SIZE:2}`
    - `spring.task.execution.pool.max-size`: `${SPRING_TASK_EXECUTION_POOL_MAX_SIZE:4}`
    - `spring.task.execution.pool.queue-capacity`: `${SPRING_TASK_EXECUTION_POOL_QUEUE_CAPACITY:50}`
    - `spring.task.execution.pool.allow-core-thread-timeout`: `true`
    - `spring.task.execution.shutdown.await-termination`: `true`
    - `spring.task.execution.shutdown.await-termination-period`: `${SPRING_TASK_EXECUTION_SHUTDOWN_AWAIT_TERMINATION_PERIOD:15s}`
    - Política de saturación: rechazo explícito (`AbortPolicy`, comportamiento nativo de `ThreadPoolTaskExecutor` cuando la cola está llena).

- **Rationale**:
  - Atiende directamente **FR-002**, **FR-003**, **US1**, **SC-001**, **SC-005** y las aclaraciones de la sesión del 28/11/2026 (`connection-timeout = 15 s`, `keep-alive = 30 s`, acotamiento del pool y cola `@Async`).
  - Reducir `threads.max` de `200` a `20` recorta en un 90 % la concurrencia de hilos simultáneos contra el pool de `5` conexiones de BD y acota la memoria de pilas a `20 × 256 KB = 5 MB`, limitando además los arreglos binarios de `5 MB` en vuelo durante descargas/cargas simultáneas (**Edge Case 1**).
  - Mantener `max-connections = 100` y `accept-count = 50` permite absorber ráfagas de `40` solicitudes concurrentes (**SC-001**) sin rechazos prematuros mientras los `20` hilos trabajadores procesan la carga de forma ordenada dentro del presupuesto de `512 MB`.
  - Los límites `connection-timeout = 15s` y `keep-alive-timeout = 30s` cierran sockets lentos o inactivos detrás de proxies reversos de Render y Railway (**Edge Case 6**).
  - La auditoría del código reveló que `OrderPaymentEventListener.onOrderPaymentApproved` (`@Async`) invoca a `OrderReceiptEmailService.dispatchReceipt` (`@Async`), consumiendo dos despachos en el ejecutor compartido por pago aprobado. Un `core-size = 2` y `max-size = 4` con `queue-capacity = 50` evita bloqueos por inanición de hilos, elimina el riesgo de cola ilimitada (`Integer.MAX_VALUE` por defecto en Spring Boot) y garantiza que el exceso sea rechazado de forma explícita sin crecer en memoria (**SC-005**).
  - `await-termination-period = 15s` encaja con holgura dentro de la ventana de drenaje global de `20s` (**FR-005**).

- **Alternatives considered**:
  - *Tomcat más restrictivo (`threads.max = 16`, `max-connections = 64`, `accept-count = 40`)*: descartado para evitar encolamiento excesivo en el límite de `40` concurrentes de `SC-001` cuando coexisten conexiones keep-alive abiertas.
  - *Política `CallerRunsPolicy` en el ejecutor `@Async`*: descartada porque si el servidor SMTP remoto demora o se bloquea, ejecutar el envío en el hilo invocador secuestraría hilos HTTP de Tomcat y degradaría la disponibilidad general del API.
  - *Definir un `@Bean TaskExecutor` personalizado en Java*: descartado por Principio IV (KISS); la autoconfiguración estándar de Spring Boot (`spring.task.execution.*`) cubre todos los parámetros con soporte 12-Factor nativo sin código adicional.

---

## D-03 — Mapa completo de parametrización 12-Factor y preservación de literales de HikariCP

- **Decision**: Exponer toda la configuración de dimensionamiento por variables de entorno sobre la misma imagen Docker, estructurada en tres perfiles operativos de referencia (`512 MB`, `1–2 GB` y `4+ GB` orientados a crecimiento institucional de `~20.000` comensales en `4` sedes):
  - **Memoria y compilación JVM**: `JVM_MIN_HEAP`, `JVM_MAX_HEAP`, `JVM_MAX_METASPACE`, `JVM_CODE_CACHE`, `JVM_DIRECT_MEMORY`, `JVM_THREAD_STACK`, `JVM_GC_OPTS`, `JVM_TIERED_STOP_AT_LEVEL`, `JVM_HEAP_FREE_OPTS`, `JVM_CDS_OPTS`, `JVM_EXTRA_OPTS`.
  - **Concurrencia HTTP, timeouts y apagado**: `SERVER_TOMCAT_THREADS_MAX`, `SERVER_TOMCAT_THREADS_MIN_SPARE`, `SERVER_TOMCAT_MAX_CONNECTIONS`, `SERVER_TOMCAT_ACCEPT_COUNT`, `SERVER_TOMCAT_CONNECTION_TIMEOUT`, `SERVER_TOMCAT_KEEP_ALIVE_TIMEOUT`, `SERVER_SHUTDOWN_TIMEOUT`.
  - **Ejecutor asíncrono**: `SPRING_TASK_EXECUTION_POOL_CORE_SIZE`, `SPRING_TASK_EXECUTION_POOL_MAX_SIZE`, `SPRING_TASK_EXECUTION_POOL_QUEUE_CAPACITY`, `SPRING_TASK_EXECUTION_SHUTDOWN_AWAIT_TERMINATION_PERIOD`.
  - **Pool de base de datos (HikariCP)**: conservar en `application.yml` los enteros literales actuales (`connection-timeout: 30000`, `validation-timeout: 5000`, `maximum-pool-size: 5`, `minimum-idle: 5`, `idle-timeout: 600000`, `max-lifetime: 1800000`) y sobreescribirlos en despliegues mayores vía *relaxed binding* nativo de Spring Boot (`SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE`, `SPRING_DATASOURCE_HIKARI_MINIMUM_IDLE`, `SPRING_DATASOURCE_HIKARI_CONNECTION_TIMEOUT`, `SPRING_DATASOURCE_HIKARI_VALIDATION_TIMEOUT`).
  - **Caché de sesiones y estructuras de seguridad**: `APP_CACHE_USER_SESSION_MAX_SIZE` (default `2000`; `10000` en `1–2 GB`; `25000` en `4+ GB`), `APP_SECURITY_RATE_LIMITING_LOGIN_MAX_EMAIL_ENTRIES` (default `10000`), `APP_SECURITY_RATE_LIMITING_LOGIN_MAX_IP_ENTRIES` (default `10000`), `APP_SECURITY_PASSWORD_RESET_COOLDOWN_MAX_ENTRIES` (default `10000`).

- **Rationale**:
  - Atiende directamente **FR-003**, **FR-008**, **US2**, **US5**, **SC-003**, **SC-006** y el **Edge Case de compatibilidad con pruebas existentes**.
  - La auditoría verificó que `NeonDataSourceConfigurationTest` (L49–56) y `NeonDataSourceConfigurationYamlTest` (L39–41) inspeccionan el YAML sin resolver y asertan enteros literales (`30000`, `5000`, `5`, `5`). Mantener los literales en `application.yml` y aprovechar el enlace relajado estándar de Spring Boot cumple `spec.md §Assumptions` al 100 % sin romper ninguna prueba de `017` ni `028`.
  - Además, como `${VAR:default}` de Spring Boot no hace fallback ante cadena vacía (`""`), el `ENTRYPOINT` de `Dockerfile` ejecuta `unset` de variables vacías de gobernanza antes de `exec java`, y `UserSessionCache`, `RateLimitingService` y `PasswordResetService` inyectan su tope como `String` con parseo defensivo (`null`, en blanco, no numérico o `<= 0` → default), garantizando arranque seguro tanto en Docker como en ejecución Java directa (**Edge Case 2**).

- **Alternatives considered**:
  - *Reemplazar `maximum-pool-size: 5` por `${SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE:5}` en `application.yml`*: descartado porque convierte el nodo YAML en `String` y rompe las aserciones de tipo entero en `NeonDataSourceConfigurationTest` y `NeonDataSourceConfigurationYamlTest`, contradiciendo `FR-008` y `spec.md §Assumptions`.
  - *Crear perfiles Spring separados (`application-render512.yml`, `application-railway2g.yml`)*: descartado porque acopla el código a proveedores específicos y obliga a activar perfiles rígidos en lugar de aplicar configuración 12-Factor ortogonal por variable de entorno.

---

## D-04 — Optimización de arranque en frío en fase de construcción basada en evidencia (`jarmode=tools extract` + AppCDS condicional)

- **Decision**: Preparar el empaquetado del backend en dos pasos dentro de `easyeat/backend/Dockerfile`, condicionados a verificación empírica bajo `0,1` vCPU y `512 MB`:
  1. **Extracción en fase de construcción (`Spring Boot 3.3 jarmode=tools extract`)**: descomprimir el *fat JAR* en la etapa de build mediante `java -Djarmode=tools -jar /workspace/target/*.jar extract --destination /workspace/extracted` (lo que genera `/workspace/extracted/*.jar` y `/workspace/extracted/lib/*.jar`) y copiar por separado `/workspace/extracted/lib/` a `/app/lib/` y `/workspace/extracted/*.jar` renombrado a `/app/app.jar`. Esto elimina la descompresión anidada en tiempo de arranque manteniendo la ruta `/app/app.jar` exigida por `BackendDockerfileContractTest`.
  2. **Carga previa de metadatos de clases mediante AppCDS dinámico (`application.jsa`)**: ejecutar una pasada de entrenamiento durante la etapa de runtime (`eclipse-temurin:21-jre-alpine`, misma JVM y mismo `classpath` exacto) con `-XX:ArchiveClassesAtExit=/app/application.jsa -Dspring.context.exit=onRefresh` y propiedades de entrenamiento sin conexión JDBC real (`--spring.flyway.enabled=false`, `--spring.jpa.hibernate.ddl-auto=none`, `--spring.datasource.hikari.initialization-fail-timeout=-1`, `--spring.jpa.database=POSTGRESQL`, `--spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.PostgreSQLDialect`, `--spring.sql.init.mode=never`, sin modificar código de negocio) y transferir la propiedad del archivo a `easyeat:easyeat`. En ejecución se pasa `-Xshare:auto -XX:SharedArchiveFile=/app/application.jsa` a través de `JVM_CDS_OPTS` (configurable y desactivable).
  3. **Compuerta de conservación por evidencia**: si el entrenamiento completa limpio en `docker build` y la medición controlada bajo `0,1` vCPU y `512 MB` comparada *apples-to-apples* contra la línea base local en el mismo host (`T002`) demuestra que AppCDS logra ganancia real (`≥ 10 %` adicional sobre `extract` solo, o alcanza `≥ 35 %` total sobre `T002`) manteniendo reposo `≤ 290 MB` y compatibilidad total al sobreescribir flags en tiers mayores, se conservan ambas técnicas; si falla el entrenamiento o no aporta mejora verificable, se retira la generación del `.jsa` y `JVM_CDS_OPTS` conservando exclusivamente el layout extraído (`≥ 20 %`), sin dejar configuración muerta (**Edge Case 5**).
  4. **Exclusión explícita de Spring AOT (`spring-boot:process-aot`)**: no incorporar generación AOT en Maven para evitar congelar condiciones `@Profile` o `@ConditionalOnProperty` en tiempo de compilación.

- **Rationale**:
  - Atiende directamente **FR-004**, **US3**, **SC-004**, la aclaración **Q2** del 28/11/2026 y el **Edge Case de optimización sin beneficio medible**.
  - Spring Boot `3.3.4` y `eclipse-temurin:21-jre-alpine` soportan de forma nativa tanto `jarmode=tools extract` como CDS dinámico sin dependencias adicionales.
  - Usar `-Xshare:auto` (nunca `-Xshare:on`) garantiza que al migrar la misma imagen a Railway y cambiar `JVM_GC_OPTS` o tamaño de heap, si el archivo `.jsa` no coincide con los nuevos parámetros de compresión de punteros, la JVM continúe arrancando limpiamente sin fallar (**FR-003**, **US2**).
  - La exclusión de `spring-boot:process-aot` preserva la compatibilidad total con perfiles `dev`/`local`/`test`, Testcontainers y conmutación dinámica de `JavaMailSender` (Principio IV y Principio IX).

- **Alternatives considered**:
  - *Solo fat JAR sin extracción*: descartado porque penaliza cada arranque en frío en `0,1` vCPU con descompresión en memoria de decenas de JARs anidados.
  - *Compilación nativa GraalVM (`native-image`)*: descartada por complejidad operativa desproporcionada, incompatibilidades frecuentes con Hibernate/Flyway/reflexión dinámica y tiempos/costos de compilación excesivos (Principio IV).
  - *Spring AOT `process-aot`*: descartado por riesgo de congelar condiciones de bean en build time y fragilidad ante sobreescritura de propiedades en runtime.

---

## D-05 — Propagación directa de `SIGTERM`, sondas `liveness`/`readiness` y apagado ordenado

- **Decision**:
  - **Propagación de señal al proceso principal**: lanzar la JVM con `exec java` en `Dockerfile` para que `java` ejecute como `PID 1` y reciba `SIGTERM` sin procesos intermedios que absorban la señal.
  - **Apagado ordenado (`graceful shutdown`)**: configurar en `application.yml`:
    - `server.shutdown: graceful`
    - `spring.lifecycle.timeout-per-shutdown-phase: ${SERVER_SHUTDOWN_TIMEOUT:20s}`
    - Coordinado con `spring.task.execution.shutdown.await-termination: true` (`15s`) y el cierre automático del pool HikariCP al cerrarse el contexto de Spring.
  - **Sondas de ciclo de vida integradas**: habilitar en `application.yml`:
    - `management.endpoint.health.probes.enabled: true`
    - Preservar exactamente `management.endpoints.web.exposure.include: health` y `management.endpoint.health.show-details: when-authorized` (compatibilidad estricta con `ActuatorHealthEndpointConfigurationYamlTest` y `ActuatorHealthEndpointIntegrationTest`).
  - **Regla de seguridad en `SecurityConfig`**: ampliar los matchers públicos exclusivamente con `"/actuator/health/liveness"` y `"/actuator/health/readiness"` junto al existente `"/actuator/health"`, sin abrir ningún otro endpoint de Actuator ni métricas públicas.

- **Rationale**:
  - Atiende directamente **FR-005**, **US3**, **SC-004**, el **Edge Case de terminación sin conexiones activas** y la aclaración del 28/11/2026 sobre observabilidad sin métricas internas públicas.
  - Al recibir `SIGTERM`, Spring Boot con `server.shutdown: graceful` y `probes.enabled: true` transiciona inmediatamente `ReadinessState` a `REFUSING_TRAFFIC` (`/actuator/health/readiness` pasa a `503 OUT_OF_SERVICE`), deja de aceptar nuevas solicitudes HTTP, drena las solicitudes en vuelo hasta `20 s`, finaliza las tareas `@Async` hasta `15 s` y cierra ordenadamente el pool HikariCP saliendo con código `0`. Si no hay solicitudes activas, concluye en pocos segundos sin esperar el máximo de `20 s` (**Edge Case 4**).
  - La auditoría de `SecurityConfig.java` (L111) detectó que hoy solo `"/actuator/health"` está exento de JWT; habilitar `liveness` y `readiness` sin agregar ambas rutas explícitas produciría `401 Unauthorized` en las sondas de plataforma. Agregar las dos rutas explícitas (en lugar de un comodín amplio) minimiza la superficie expuesta y preserva el contrato `04-health-check-contract.md` de Spec `017`.

- **Alternatives considered**:
  - *Exponer `/actuator/metrics` o `/actuator/prometheus`*: descartado explícitamente por la aclaración del 28/11/2026 y **FR-005** (prohíbe exponer métricas internas de forma pública).
  - *Permitir `/actuator/**` en `SecurityConfig`*: descartado por principio de menor privilegio; listar explícitamente `/actuator/health`, `/actuator/health/liveness` y `/actuator/health/readiness` impide exposición accidental futura.
  - *Apagado inmediato (`server.shutdown: immediate`)*: descartado porque aborta solicitudes en vuelo y deja transacciones/conexiones JDBC interrumpidas durante despliegues.

---

## D-06 — Acotamiento estricto de estructuras de seguridad en memoria y purga proactiva por TTL en todas las cachés

- **Decision**:
  - **Acotamiento de cardinalidad (`10.000` entradas por defecto, parametrizables por entorno)** en las tres estructuras expuestas a tráfico externo no autenticado:
    1. `RateLimitingService.emailAttempts`: `maximumSize` por defecto `10.000` (`app.security.rate-limiting.login.max-email-entries`, env `APP_SECURITY_RATE_LIMITING_LOGIN_MAX_EMAIL_ENTRIES`), conservando `expireAfterWrite(15, MINUTES)` y `MAX_EMAIL_ATTEMPTS = 5`.
    2. `RateLimitingService.ipAttempts`: `maximumSize` por defecto `10.000` (`app.security.rate-limiting.login.max-ip-entries`, env `APP_SECURITY_RATE_LIMITING_LOGIN_MAX_IP_ENTRIES`), conservando `expireAfterWrite(1, HOURS)` y `MAX_IP_ATTEMPTS = 50`.
    3. `PasswordResetService.emailCooldownCache`: `maximumSize` por defecto `10.000` (`app.security.password-reset.cooldown-max-entries`, env `APP_SECURITY_PASSWORD_RESET_COOLDOWN_MAX_ENTRIES`), conservando `expireAfterWrite(60, SECONDS)`. La clave heredada `app.security.rate-limiting.reset` ya presente en `application.yml` se preserva intacta para no alterar configuraciones preexistentes, agrupando el nuevo límite junto a las propiedades activas de `app.security.password-reset`.
  - **Parametrización de `UserSessionCache`**: inyectar `app.cache.user-session.max-size` (default `2000`, env `APP_CACHE_USER_SESSION_MAX_SIZE`) conservando `public static final long MAX_SIZE = 2000L`, `public static final long TTL_MINUTES = 5L` y el constructor público de 1 argumento `UserSessionCache(UserRepository)` para preservar el 100 % de `UserSessionCacheTest` (**FR-008**).
  - **Purga proactiva por TTL en las 7 cachés Caffeine**: configurar `.scheduler(Scheduler.systemScheduler())` en `RateLimitingService` (x2), `PasswordResetService`, `UserSessionCache`, `BrandingCache`, `OperatingScheduleCache` y `DietaryTaxonomyCache`.
  - **Guardas defensivas ante valores vacíos o inválidos**: `UserSessionCache`, `RateLimitingService` y `PasswordResetService` reciben sus propiedades de tope como `String` y las parsean defensivamente; si llega `null`, cadena vacía/en blanco (`""`), valor no numérico o `<= 0`, cada componente aplica su constante segura por defecto (`10000` o `2000`) sin lanzar `TypeMismatchException` ni crear una caché sin límite (**Edge Case 2**).
  - **Constructores preservados y soporte testeable**: mantener las firmas públicas usadas por tests existentes (`RateLimitingService()`, `PasswordResetService(5-arg)`, `UserSessionCache(UserRepository)`) y ofrecer constructores sobrecargados con `@Autowired` (y opcionalmente `Ticker` / `Scheduler` con visibilidad de paquete para verificar expiración proactiva determinista en tests unitarios de `SC-005`).

- **Rationale**:
  - Atiende directamente **FR-003**, **FR-006**, **FR-008**, **US4**, **SC-005**, **Edge Case 3** y las aclaraciones del 28/11/2026.
  - Caffeine utiliza W-TinyLFU para desalojo acotado: ante un escaneo masivo con `50 000` orígenes distintos, el tamaño retenido converge por debajo o igual a `10.000` entradas (`< 2 MB` combinados para las estructuras de login), priorizando la retención de claves con mayor frecuencia reciente (atacantes activos) y desalojando orígenes de un único intento (**Edge Case 3**).
  - En Java 21 con Caffeine 3.x (ya declarado en `pom.xml`), `Scheduler.systemScheduler()` se apoya en `CompletableFuture.delayedExecutor` con un único hilo demonio compartido por toda la JVM (cero hilos adicionales por caché y cero dependencias nuevas), liberando memoria al vencer el TTL incluso cuando no llega tráfico posterior (**FR-006**).
  - La auditoría confirmó que estas 7 cachés representan el 100 % de las estructuras de caché/mapa en memoria del backend (`EmailChangeService` persiste marcas de tiempo en PostgreSQL y `OrderExpirationScheduler` consulta la BD).

- **Alternatives considered**:
  - *Crear un `ScheduledExecutorService` dedicado por caché o un `@Scheduled` que invoque `cleanUp()`*: descartado porque agrega hilos/tareas periódicas redundantes cuando `Scheduler.systemScheduler()` de Caffeine ya resuelve la purga proactiva con costo prácticamente nulo.
  - *Externalizar el control de tasa a Redis*: descartado explícitamente por la especificación (`spec.md §Assumptions`); se documenta únicamente como criterio para una futura topología multi-réplica (**FR-009**).

---

## D-07 — Higiene operativa de producción y supresión de componentes de desarrollo

- **Decision**:
  1. **Supresión del gestor de usuarios en memoria y contraseña temporal en logs**: excluir `UserDetailsServiceAutoConfiguration` en `EasyEatApplication` mediante `@SpringBootApplication(exclude = {UserDetailsServiceAutoConfiguration.class})`.
  2. **Desactivación de utilidades locales de administración/diagnóstico en producción**: declarar explícitamente `spring.jmx.enabled: false` y `spring.application.admin.enabled: false` en `application.yml`.
  3. **Desactivación del formateo cosmético de SQL en producción**: cambiar `spring.jpa.properties.hibernate.format_sql` a `false` (y declarar `spring.jpa.show-sql: false`) en `application.yml`, preservando `show-sql: true` y agregando `properties.hibernate.format_sql: true` únicamente en `application-dev.yml` y `application-local.yml`.

- **Rationale**:
  - Atiende directamente **FR-007**, **US4** y **SC-005** (`0` advertencias de contraseñas temporales generadas en arranque productivo).
  - La auditoría confirmó que `SecurityConfig` opera con autenticación stateless vía `JwtAuthenticationFilter` + `UserSessionCache` sin definir ningún bean `UserDetailsService`, motivo por el cual Spring Boot activaba `UserDetailsServiceAutoConfiguration` y emitía `Using generated security password:` en cada arranque. También se verificó que existen `0` referencias a `@WithUserDetails` o `UserDetailsService` en toda la suite de pruebas del backend, garantizando compatibilidad total (**SC-006**).
  - Desactivar `hibernate.format_sql` en `application.yml` evita asignaciones innecesarias de `String` y CPU en Hibernate durante consultas productivas, manteniendo la legibilidad en desarrollo local (`dev` y `local`).
  - Desactivar explícitamente `spring.jmx.enabled` y `spring.application.admin.enabled` evita registro de MBeans locales innecesarios en contenedor de producción.

- **Alternatives considered**:
  - *Registrar un bean `UserDetailsService` dummy que lance `UsernameNotFoundException`*: descartado porque añade código artificial que no representa ningún concepto real del dominio (Principio IV); excluir `UserDetailsServiceAutoConfiguration` es el mecanismo idiomático y declarativo de Spring Boot para aplicaciones puramente JWT.
  - *Silenciar únicamente el logger `UserDetailsServiceAutoConfiguration` a nivel `ERROR`*: descartado porque enmascara el síntoma sin eliminar la creación innecesaria del `InMemoryUserDetailsManager` y su contraseña generada (viola el principio de cero deuda técnica y Principio VI).

---

## D-08 — Preservación de invariantes de Spec 017 y Spec 028

- **Decision**: Tratar como invariantes verificables no negociables en diseño y pruebas:
  - **De Spec `017` (`easyeat/backend`)**: construcción multi-etapa `maven:3.9.9-eclipse-temurin-21-alpine` → `eclipse-temurin:21-jre-alpine`, creación y ejecución bajo usuario no privilegiado `easyeat` (`UID != 0`), cero archivos `.java` y ausencia de `mvn` en la imagen de runtime, exclusiones en `.dockerignore` (`target/`, `.git/`, `.idea/`, `.env*`), `server.port: ${PORT:8080}`, `spring.datasource.url/username/password` parametrizados, `management.endpoints.web.exposure.include: health`, `management.endpoint.health.show-details: when-authorized`.
  - **De Spec `028`**: preservación íntegra de las 4 cachés coherentes (`UserSessionCache`, `BrandingCache`, `OperatingScheduleCache`, `DietaryTaxonomyCache`) con sus invalidaciones sincrónicas y `@EntityListeners` JPA, `ETag`/`304 Not Modified` sin lectura `BYTEA` y cabeceras `Cache-Control` exactas en fotos/logotipos/avatares, compresión HTTP GZIP (`enabled: true`, `min-response-size: 1024`, `mime-types: application/json,application/problem+json`), HikariCP `minimum-idle: 5` y `maximum-pool-size: 5`, y migraciones Flyway de índices compuestos sin cambios.
  - **De negocio y contratos públicos**: cero modificaciones en frontend, rutas REST de negocio, esquemas JSON, migraciones de BD ni permisos de los 4 roles (`Comensal`, `Encargado del Mostrador`, `Chef`, `Administrador`).

- **Rationale**:
  - Atiende directamente **FR-008**, **SC-006**, el **Principio I** (la especificación es la fuente de verdad), el **Principio V** (alcance acotado) y la autorización single-tier del **Principio X** otorgada el 28/11/2026.

- **Alternatives considered**:
  - *Cambiar la imagen base de runtime a Distroless o Debian Slim*: descartado porque rompería los contratos y verificaciones heredadas de Spec `017` (`eclipse-temurin:21-jre-alpine`, `adduser`, inspección vía `sh`) sin aportar ganancia suficiente frente a Alpine JRE 21.

---

## D-09 — Enmienda contractual de Spec 017, pruebas de empaquetado y documentación operativa en `README.md`

- **Decision**:
  - Mantener intactos los archivos históricos de `specs/017-render-deploy-docker/*` y formalizar los contratos vigentes actualizados en `specs/029-backend-resource-efficiency/contracts/*` (enmienda trazable conforme a Principios I y VII).
  - En la fase de implementación, actualizar los artefactos ejecutables heredados de Spec `017`:
    1. `easyeat/backend/src/test/java/com/easyeat/config/BackendDockerfileContractTest.java`: validar las etapas Maven/JRE Alpine, `USER easyeat`, ausencia del obsoleto `-XX:MaxRAMPercentage=75.0`, presencia de `-XX:+UseContainerSupport`, presupuestos parametrizables con defaults seguros para `512 MB`, `exec java` (propagación de `SIGTERM`) y layout preparado en fase de construcción (`/app/app.jar`).
    2. `easyeat/backend/src/test/resources/scripts/verify-backend-image.sh`: conservar las verificaciones de usuario `easyeat`, `0` archivos `.java` y ausencia de `mvn`, y actualizar la sección 6 para inspeccionar el nuevo `ENTRYPOINT` (`exec java`, `-XX:+UseContainerSupport`, defaults parametrizables para `512 MB`, ausencia de `MaxRAMPercentage=75.0`) y comprobar que la sobreescritura por variables de entorno surte efecto sin reconstruir la imagen.
    3. `easyeat/backend/.env.example`: documentar las nuevas variables de entorno opcionales con sus defaults seguros de `512 MB`.
    4. `README.md`: incorporar una sección operativa dedicada de **Despliegue, perfiles por tier y escalabilidad** con las tablas exactas de variables de entorno para `512 MB` (Render Free), `1–2 GB` (Railway inicial) y `4+ GB` (Railway institucional `~20.000` comensales en `4` sedes) y los criterios arquitectónicos de evolución multi-réplica (sesión/cachés distribuidas, control de tasa compartido, almacenamiento externo de binarios `BYTEA`, `sticky sessions` vs estado compartido).
  - **Exclusión deliberada de script permanente de estrés / job de CI**: conforme a la aclaración del 28/11/2026, no se versiona un script permanente de estrés ni un nuevo workflow de CI; `SC-001` y `SC-002` se validan empíricamente al cierre siguiendo `quickstart.md`.

- **Rationale**:
  - Atiende directamente **FR-009**, **US2 (escenario 3)**, **US5**, **SC-006** y la decisión consensuada **Q4** del 28/11/2026 (documentación directa en `README.md` sin crear un directorio documental separado en `easyeat/backend/docs/`).
  - Evita documentación dispersa que derive con el tiempo y asegura que `mvn verify` y `verify-backend-image.sh` actúen como red de seguridad ejecutable contra la reintroducción de `-XX:MaxRAMPercentage=75.0` (Principios III y VII).

- **Alternatives considered**:
  - *Crear un archivo independiente en `easyeat/backend/docs/deployment-scaling-guide.md`*: descartado por decisión explícita del responsable del proyecto (A4 del 28/11/2026) para centralizar la guía operativa en `README.md`.
  - *Agregar un job permanente de estrés en GitHub Actions*: descartado por aclaración vinculante del 28/11/2026 para evitar mantenimiento prematuro antes de una eventual migración del almacenamiento binario `BYTEA`.
