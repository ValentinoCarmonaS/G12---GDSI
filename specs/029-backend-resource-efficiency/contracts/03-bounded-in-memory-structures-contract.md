# Contrato 03 — Estructuras acotadas en memoria y purga proactiva por TTL

**Scope**: Estructuras en memoria basadas en `com.github.ben-manes.caffeine:caffeine` del backend (`RateLimitingService`, `PasswordResetService`, `UserSessionCache`, `BrandingCache`, `OperatingScheduleCache`, `DietaryTaxonomyCache`).  
**Trazabilidad**: `FR-003`, `FR-006`, `FR-008` | `US2`, `US4` | `SC-003`, `SC-005`, `SC-006`.

---

## 1. Estructuras expuestas a tráfico externo (control de tasa y enfriamiento)

| Componente | Estructura interna | Tope default (`512 MB`) | Variable de entorno (override) | Propiedad Spring | TTL (`expireAfterWrite`) | Regla funcional preservada |
|---|---|---|---|---|---|---|
| `RateLimitingService` | `emailAttempts` (`Cache<String, AtomicInteger>`) | `10.000` | `APP_SECURITY_RATE_LIMITING_LOGIN_MAX_EMAIL_ENTRIES` | `app.security.rate-limiting.login.max-email-entries` | `15 min` | Bloqueo a los `5` fallos (`MAX_EMAIL_ATTEMPTS`), normalización `trim().toLowerCase()`, reset en login exitoso. |
| `RateLimitingService` | `ipAttempts` (`Cache<String, AtomicInteger>`) | `10.000` | `APP_SECURITY_RATE_LIMITING_LOGIN_MAX_IP_ENTRIES` | `app.security.rate-limiting.login.max-ip-entries` | `1 hora` | Bloqueo a los `50` fallos (`MAX_IP_ATTEMPTS`), normalización `trim()`. |
| `PasswordResetService` | `emailCooldownCache` (`Cache<String, Instant>`) | `10.000` | `APP_SECURITY_PASSWORD_RESET_COOLDOWN_MAX_ENTRIES` | `app.security.password-reset.cooldown-max-entries` | `60 s` | Enfriamiento de `60 s` por correo con respuesta silenciosa anti-enumeración. |

### Garantías de acotamiento y comportamiento bajo saturación
1. **Huella de memoria acotada**: Las dos estructuras de `RateLimitingService` con `10.000` entradas cada una consumen `< 2 MB` combinados en heap.
2. **Saturación (`SC-005` / Edge Case 3)**: Ante `50 000` orígenes distintos (correos o direcciones IP), el tamaño retenido tras mantenimiento (`cleanUp()`) permanece `<= maximumSize` (`10.000` por defecto). La política W-TinyLFU de Caffeine desaloja orígenes antiguos o aislados preservando el bloqueo sobre atacantes activos repetidos.
3. **Guarda defensiva de configuración (`Edge Case 2`)**: `RateLimitingService`, `PasswordResetService` y `UserSessionCache` reciben sus propiedades de tamaño máximo como `String` y aplican parseo defensivo: si el valor es `null`, vacío/en blanco (`""`), no numérico o `<= 0`, el servicio revierte al valor por defecto seguro (`10.000` o `2.000`) sin lanzar `TypeMismatchException` ni abortar el arranque.

---

## 2. Cachés de aplicación y sesión (heredadas de Spec `028`)

| Componente | Tope default (`512 MB`) | Sobreescribible por env | TTL (`expireAfterWrite`) | Invalidación de coherencia preservada |
|---|---|---|---|---|
| `UserSessionCache` | `2.000` (`MAX_SIZE = 2000L`) | Sí: `APP_CACHE_USER_SESSION_MAX_SIZE` (`app.cache.user-session.max-size`, `10.000+` en tiers pagos) | `5 min` (`TTL_MINUTES = 5L`) | Evict sincrónico en mutaciones + `@EntityListeners(UserEntityListener)` + nunca cachea `Optional.empty()`. |
| `BrandingCache` | `200` (`MAX_SIZE = 200L`) | Fijo acotado (baja cardinalidad por establecimiento) | `15 min` (`TTL_MINUTES = 15L`) | Evict sincrónico de vistas `DINER` y `ADMIN` + `@EntityListeners(BrandingEntityListener)`. |
| `OperatingScheduleCache` | `200` (`MAX_SIZE = 200L`) | Fijo acotado (baja cardinalidad por establecimiento) | `15 min` (`TTL_MINUTES = 15L`) | Evict sincrónico + `@EntityListeners(ScheduleEntityListener)`. |
| `DietaryTaxonomyCache` | `1` (`MAX_SIZE = 1L`) | Fijo acotado (clave única `"ALL"`) | `60 min` (`TTL_MINUTES = 60L`) | `evictAll()`. |

---

## 3. Política transversal de purga proactiva por TTL (`FR-006`)

- **Mecanismo obligatorio**: Todas las instancias `Caffeine.newBuilder()` de los 6 componentes anteriores (7 cachés en total) deben configurarse con `.scheduler(Scheduler.systemScheduler())`.
- **Propiedad operativa**: Al cumplirse el TTL de cualquier entrada, Caffeine programa y ejecuta la limpieza proactivamente sin depender de nuevas lecturas o escrituras sobre la caché, evitando retención ociosa de memoria tras picos de tráfico.
- **Costo de recursos**: `Scheduler.systemScheduler()` reutiliza el planificador diferido compartido de Java 21 (`CompletableFuture.delayedExecutor`) sin crear hilos dedicados por caché ni agregar dependencias externas.

---

## 4. Invariantes preservados y compatibilidad con pruebas existentes (`FR-008`, `SC-006`)

- `RateLimitingService` conserva su constructor sin argumentos `RateLimitingService()` (usado por `RateLimitingServiceTest`), sus constantes `MAX_EMAIL_ATTEMPTS = 5` y `MAX_IP_ATTEMPTS = 50`, y todos sus métodos públicos (`isLoginLocked`, `recordLoginFailure`, `resetLoginAttempts`, `clear`).
- `PasswordResetService` conserva su constructor de 5 argumentos (usado por `PasswordResetServiceTest`) y toda la semántica anti-enumeración, revocación de tokens pendientes e incremento de `tokenVersion`.
- `UserSessionCache`, `BrandingCache`, `OperatingScheduleCache` y `DietaryTaxonomyCache` conservan todas sus constantes públicas (`MAX_SIZE`, `TTL_MINUTES`), firmas públicas y constructores usados en `UserSessionCacheTest`, `BrandingCacheTest`, `OperatingScheduleCacheTest`, `DietaryTaxonomyCacheTest` y `SessionAndMetadataCacheCoherenceIntegrationTest`.
- Se mantiene la prohibición absoluta de Spec `028`: stock, reservas temporales y ocupación de turnos nunca ingresan en cachés en memoria del servidor.
