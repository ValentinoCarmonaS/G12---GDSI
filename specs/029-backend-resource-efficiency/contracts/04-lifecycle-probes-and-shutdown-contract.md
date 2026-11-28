# Contrato 04 — Sondas de ciclo de vida, higiene operativa y apagado ordenado

**Scope**: Endpoints de salud y sondas de ciclo de vida en `application.yml` y `SecurityConfig.java`, apagado ordenado (`graceful shutdown`) de Tomcat, ejecutor `@Async` y HikariCP, e higiene productiva por defecto (`EasyEatApplication.java`, `application.yml`, `application-dev.yml`, `application-local.yml`).  
**Trazabilidad**: `FR-005`, `FR-007`, `FR-008` | `US3`, `US4` | `SC-004`, `SC-005`, `SC-006`.

---

## 1. Sondas de ciclo de vida bajo el punto de salud estándar (`FR-005`)

### 1.1. Endpoints expuestos públicamente (`permitAll()` en `SecurityConfig`)

| Método | Ruta | Autenticación | Propósito operativo | Respuesta esperada (operativo) | Respuesta esperada (en apagado / fallo) |
|---|---|---|---|---|---|
| `GET` | `/actuator/health` | Pública (`permitAll`) | Sonda global de salud (preservada de Spec `017`, contrato `04-health-check-contract.md`) | `200 OK` `{"status":"UP"}` | `503 Service Unavailable` `{"status":"DOWN"}` |
| `GET` | `/actuator/health/liveness` | Pública (`permitAll`) | Sonda de vitalidad del proceso (`LivenessState`) | `200 OK` `{"status":"UP"}` | `503 Service Unavailable` `{"status":"DOWN"}` (estado `BROKEN`) |
| `GET` | `/actuator/health/readiness` | Pública (`permitAll`) | Sonda de disponibilidad para tráfico (`ReadinessState`), integrada al apagado ordenado | `200 OK` `{"status":"UP"}` | `503 Service Unavailable` `{"status":"OUT_OF_SERVICE"}` al iniciar `SIGTERM` (`REFUSING_TRAFFIC`) |

### 1.2. Restricciones de superficie pública (invariantes de seguridad)
1. `management.endpoints.web.exposure.include` permanece exactamente `health` (no se exponen `metrics`, `prometheus`, `env`, `beans`, `heapdump` ni ningún otro endpoint de Actuator).
2. `management.endpoint.health.show-details` permanece exactamente `when-authorized` (clientes anónimos nunca reciben `components`, `db`, `diskSpace` ni metadatos internos).
3. `management.endpoint.health.probes.enabled` se fija en `true`.
4. `SecurityConfig` autoriza explícitamente únicamente `"/actuator/health"`, `"/actuator/health/liveness"` y `"/actuator/health/readiness"` (sin comodines amplios sobre `/actuator/**`).

---

## 2. Protocolo de apagado ordenado (`SIGTERM` → drenaje → salida limpia)

| Fase | Disparador | Comportamiento garantizado | Límite parametrizable |
|---|---|---|---|
| 1. Recepción de señal | Orquestador envía `SIGTERM` al contenedor | `java` recibe `SIGTERM` directamente como `PID 1` (vía `exec java` en `Dockerfile`). | Inmediato |
| 2. Corte de tráfico nuevo | Spring inicia cierre del contexto (`server.shutdown: graceful`) | `ReadinessState` cambia a `REFUSING_TRAFFIC` (`/actuator/health/readiness` → `503`) y Tomcat deja de aceptar nuevas conexiones entrantes. | Inmediato |
| 3. Drenaje HTTP en vuelo | Solicitudes HTTP ya aceptadas continúan ejecutándose | Todas las solicitudes activas finalizan con respuesta válida sin cortes abruptos. | `SERVER_SHUTDOWN_TIMEOUT` (`20s` por defecto) |
| 4. Drenaje de tareas `@Async` | Cierre del `ThreadPoolTaskExecutor` (`await-termination: true`) | Finalizan las tareas en curso (envío de comprobantes / correos) dentro de la subventana asignada. | `SPRING_TASK_EXECUTION_SHUTDOWN_AWAIT_TERMINATION_PERIOD` (`15s` por defecto) |
| 5. Liberación de recursos | Cierre de `HikariDataSource` y contexto Spring | El pool JDBC cierra sus conexiones limpiamente y el proceso finaliza con código de salida `0`. | Si no hay tráfico activo, concluye en pocos segundos sin agotar los `20s` (`Edge Case 4`). |

---

## 3. Contrato de higiene productiva por defecto (`FR-007`, `US4`, `SC-005`)

| Control de higiene | Configuración en `application.yml` / `EasyEatApplication` (producción por defecto) | Configuración en `application-dev.yml` y `application-local.yml` | Evidencia verificable |
|---|---|---|---|
| Gestor de usuarios en memoria de desarrollo | `UserDetailsServiceAutoConfiguration` excluida en `@SpringBootApplication` | Excluida (la app autentica exclusivamente por JWT + `UserRepository`) | `0` líneas `"Using generated security password:"` en logs de arranque y ausencia del bean `InMemoryUserDetailsManager`. |
| Utilidades locales de administración (JMX / Spring Admin) | `spring.jmx.enabled: false` y `spring.application.admin.enabled: false` | Desactivadas por defecto (habilitables por variable si se depura localmente) | Propiedades resueltas en `false` en contexto de producción. |
| Formateo cosmético de SQL | `spring.jpa.show-sql: false` y `spring.jpa.properties.hibernate.format_sql: false` | `spring.jpa.show-sql: true` y `spring.jpa.properties.hibernate.format_sql: true` | `format_sql` resuelto en `false` en perfil base y `true` en `dev`/`local`. |

---

## 4. Invariantes preservados y compatibilidad con Spec `017` y `028`

- `ActuatorHealthEndpointConfigurationYamlTest` continúa pasando sin modificaciones (`exposure.include == "health"` y `show-details == "when-authorized"`).
- `ActuatorHealthEndpointIntegrationTest` continúa pasando sin modificaciones (`GET /actuator/health` retorna `200 {"status":"UP"}` sin `"diskSpace"`, `"db"` ni `"components"`).
- Las reglas RBAC de todos los endpoints de negocio en `SecurityConfig` (`Comensal`, `Encargado del Mostrador`, `Chef`, `Administrador`, webhooks de Mercado Pago, CORS con `ETag`) permanecen 100 % intactas (`FR-008`).
