# EasyEat

[![CI Pipeline](https://github.com/ValentinoCarmonaS/G12---GDSI/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/ValentinoCarmonaS/G12---GDSI/actions/workflows/ci.yml)
[![codecov](https://codecov.io/gh/ValentinoCarmonaS/G12---GDSI/branch/main/graph/badge.svg)](https://codecov.io/gh/ValentinoCarmonaS/G12---GDSI)

Sistema de autenticación y gestión para locales gastronómicos y comensales.

## Requisitos previos

- Docker y Docker Compose
- Java 21
- Apache Maven 3.9+
- Node.js 18+ y npm

## Instrucciones para levantar el proyecto

### 1. Servicios auxiliares (base de datos y correo de prueba)

Iniciar los contenedores de PostgreSQL y Mailpit definidos en el backend:

```bash
cd easyeat/backend
docker compose up -d
```

- PostgreSQL queda expuesto en el puerto `5432` (usuario: `easyeat`, contraseña: `easyeat_dev_password`, base de datos: `easyeat`).
- La interfaz web de Mailpit queda accesible en `http://localhost:8025` (servidor SMTP en puerto `1025`).

### 2. Backend (Spring Boot)

#### Configuración por defecto (Mailpit local)

Por defecto, el backend está preconfigurado para conectarse a PostgreSQL en `localhost:5432` y despachar correos transaccionales a Mailpit en `localhost:1025` con remitente `noreply@easyeat.com`, sin requerir variables de entorno adicionales:

```bash
cd easyeat/backend
mvn spring-boot:run -Dspring-boot.run.profiles=dev
```

El backend estará disponible en `http://localhost:8080`.

#### Configuración personalizada o relay externo

Para utilizar un servidor SMTP real (como Gmail con Contraseña de Aplicación) o servicios dedicados (Brevo, SendGrid), consultar las variables disponibles en `easyeat/backend/.env.example` y exportarlas en la sesión de terminal antes de iniciar la aplicación:

```bash
export SPRING_MAIL_HOST=smtp.gmail.com
export SPRING_MAIL_PORT=587
export SPRING_MAIL_USERNAME="tu_correo@gmail.com"
export SPRING_MAIL_PASSWORD="tu_app_password"
export SPRING_MAIL_SMTP_AUTH=true
export SPRING_MAIL_STARTTLS_ENABLE=true
export APP_MAIL_FROM="tu_correo@gmail.com"

cd easyeat/backend
mvn spring-boot:run -Dspring-boot.run.profiles=dev
```

### 3. Frontend (React + Vite)

En otra terminal, instalar dependencias y levantar el servidor de desarrollo:

```bash
cd easyeat/frontend
npm install
npm run dev
```

La aplicación web estará disponible en `http://localhost:3000`. Las peticiones a `/api` son redirigidas automáticamente al backend en `http://localhost:8080`.

## Cuentas y credenciales de prueba

El entorno de desarrollo (`dev`) inicializa automáticamente los siguientes usuarios con sus roles y credenciales:

| Rol | Correo electrónico | Contraseña | Descripción |
| --- | --- | --- | --- |
| ADMINISTRADOR | `laura.admin@cafeparque.com` | `Password123` | Administrador de local (Café Parque) |
| ENCARGADO | `maria.encargada@cafeparque.com` | `Password123` | Encargado de salón y mostrador (Café Parque) |
| CHEF | `carlos.chef@cafeparque.com` | `Password123` | Personal de cocina (Café Parque) |
| COMENSAL | `juan.comensal@gmail.com` | `Password123` | Usuario comensal |

## Carrito de compras y datos demográficos del comensal (Feature 009)

Módulo implementado con arquitectura Spec-Driven Development (SDD):

- **Selector numérico acotado al stock real en cocina (COM-6.1.1)**: Permite seleccionar cantidades en el modal de detalle del plato e incorporar órdenes acumulando ítems sin duplicar filas.
- **Botón flotante reactivo y cálculo monetario exacto en centavos (COM-6.1.2)**: Visibilidad biyectiva contextual (visible sólo si hay ítems en el catálogo), cálculo aritmético en centavos enteros para eliminar drift de punto flotante IEEE 754.
- **Modificación interactiva, guardas de stock y rollback ante fallos de red (COM-6.1.3)**: Modificación con debounce de 300 ms, bloqueo visual al alcanzar stock límite de cocina (`POST /api/v1/cart/validate-stock`), remoción en cantidad 1 y reversión optimista determinista ante desconexión o errores del servidor.
- **Datos demográficos y avatar de perfil (COM-1.4.2)**: Edición de edad biológica (14 a 120 años), género y domicilio de contacto (`PUT /api/v1/profile/demographics`). Carga de avatar JPEG/PNG/WebP de hasta 5 MB persistido en base de datos PostgreSQL mediante Flyway `V12__extend_user_demographics_and_avatar.sql` (`BYTEA`), con eliminación diferida sujeta a confirmación en formulario.

## Confirmación de pago, tiempo estimado en vivo y branding (Feature 016)

Módulo implementado para la trazabilidad completa pospago y personalización multi-tenant de marca:

### 1. Confirmación de pago y emisión garantizada de comprobante (COM-7.3.1 - US1)
- **Pantalla verde de confirmación**: Interfaz de éxito animada con número de orden asignado y franja horaria pactada de retiro (`/checkout/confirmacion/{orderId}`).
- **Bloqueo preventivo de interfaz**: Deshabilita el botón de pago y despliega un indicador de procesamiento durante la comunicación con la pasarela para impedir cobros duplicados.
- **Despacho asíncrono e idempotente de correo**: Escucha el evento `OrderPaymentApprovedEvent` y emite de forma no bloqueante el comprobante con enlace directo de seguimiento a través de `order_receipts` (`receipt-{orderId}`), garantizando entrega incluso ante cierres de ventana del navegador.

### 2. Tiempo estimado de entrega y seguimiento en vivo (COM-7.3.2 - US2)
- **Retiro inmediato (`IMMEDIATE`)**: Minutero dinámico y barra de progreso calculados a partir de la cola real de tickets en el KDS y el estado de preparación.
- **Retiro programado (`SCHEDULED`)**: Exhibición fija del horario pactado y activación automática de cuenta regresiva dinámica en tiempo real al ingresar a los últimos 15 minutos previos al turno.
- **Ajustes de cocina y transición a listo**: Polling reactivo cada 5 segundos que refleja silenciosamente incrementos globales de demora en cocina (`PUT /api/v1/kitchen/delay`) y conmuta de forma irrevocable al estado destacado `"¡Tu pedido está listo para retirar!"` (`POST /api/v1/kitchen/tickets/{ticketId}/ready-for-pickup`).

### 3. Configuración de branding del restaurante (ADM-2.1.1 - US3)
- **Gestión desde "Mi Local" (`/admin/mi-local`)**: Carga de logotipo binario en base de datos (PostgreSQL `BYTEA` vía `V21__create_restaurant_logos.sql`), nombre de fantasía, descripción comercial y tríada cromática hexadecimal (`#RRGGBB`).
- **Contraste accesible WCAG 2.1**: Cálculo matemático automático de luminancia relativa para garantizar textos e iconos legibles (`#FFFFFF` o `#000000`).
- **Inyección dinámica de estilos y fallback institucional**: Variables CSS (`--brand-primary`, `--brand-secondary`, `--brand-accent` y contrastes) aplicadas al catálogo del comensal, con fallback institucional neutro de EasyEat ante ausencia de personalización previa.

### Endpoints principales

| Método | Endpoint | Rol / Permiso | Descripción |
| --- | --- | --- | --- |
| `GET` | `/api/v1/orders/{orderId}/confirmation-tracking` | Público (Token / Comensal) | Obtiene cabecera de confirmación y estado inicial de seguimiento |
| `GET` | `/api/v1/orders/{orderId}/live-tracking` | Público (Token / Comensal) | Consulta reactiva de estado, minutos restantes y barra de progreso |
| `PUT` | `/api/v1/kitchen/delay` | `ROLE_CHEF` | Ajusta demora global de preparación para el establecimiento |
| `POST` | `/api/v1/kitchen/tickets/{ticketId}/ready-for-pickup` | `ROLE_CHEF` | Marca un ticket de comanda listo para entrega |
| `GET` | `/api/v1/establishments/{id}/branding` | Público | Consulta de tríada cromática y metadatos de marca (con fallback) |
| `GET` | `/api/v1/establishments/{id}/logo` | Público | Descarga de contenido binario del logotipo (`image/png`, `image/jpeg`, etc.) |
| `GET` | `/api/v1/admin/establishments/{id}/branding` | `ROLE_ADMINISTRADOR` | Obtiene la configuración de marca del restaurante propio |
| `PUT` | `/api/v1/admin/establishments/{id}/branding` | `ROLE_ADMINISTRADOR` | Actualiza textos comerciales y tríada cromática |
| `POST` | `/api/v1/admin/establishments/{id}/branding/logo` | `ROLE_ADMINISTRADOR` | Carga de archivo de logotipo (hasta 2 MB) |

## Checkout con Mercado Pago, webhooks y sección Mis pedidos (Feature 018)

Este incremento unifica la redirección hacia Checkout Pro (`init_point`), el procesamiento idempotente y fail-closed de webhooks, el desbloqueo ante reservas activas (`409 ACTIVE_RESERVATION_EXISTS`) y la consulta del historial de pedidos en `/perfil#pedidos` (`GET /api/v1/orders`). Para la puesta en marcha local y la validación completa en modo incógnito, consultar [specs/018-checkout-mp-tracking-orders/quickstart.md](specs/018-checkout-mp-tracking-orders/quickstart.md).

### Configuración de Mercado Pago en Render

En el servicio Web de backend desplegado en Render se deben configurar las siguientes variables:

- `MERCADOPAGO_ACCESS_TOKEN` y `MERCADOPAGO_PUBLIC_KEY`: credenciales de la aplicación de Mercado Pago.
- `MERCADOPAGO_WEBHOOK_SECRET`: clave secreta obligatoria para validar la firma `x-signature`. Si falta o está vacía al recibir notificaciones firmadas, el endpoint responde `401 Unauthorized` y registra la alerta correspondiente en logs.
- `MERCADOPAGO_FRONTEND_BASE_URL`: URL pública HTTPS del frontend en Render para construir las URLs de retorno sin barras duplicadas.
- `MERCADOPAGO_BACKEND_BASE_URL`: URL pública HTTPS del backend usada para informar `notification_url` al crear preferencias. Si no se define en Render, se utiliza automáticamente `RENDER_EXTERNAL_URL`. En local (`localhost`), `notification_url` se omite.
- `MERCADOPAGO_SANDBOX`: indicador de entorno (`false` al operar con credenciales modernas `APP_USR-...`).

En el panel de **Mercado Pago Developers → Webhooks**, configurar la URL `<URL_PUBLICA_BACKEND>/api/v1/payments/mercadopago/webhook` para el evento **Pagos (`payment`)**. Si el envío SMTP no se encuentra habilitado, el respaldo en `order_receipts`, el seguimiento en `/pedidos/{orderId}/seguimiento` y el acceso desde `/perfil#pedidos` permanecen disponibles sin depender del correo electrónico.

### Tarjetas y estados de prueba de Mercado Pago

Para simular pagos en entorno de prueba sin cruzar cuentas reales con cuentas de prueba (`invalid_users_types_error`: *"Una de las partes con la que intentás hacer el pago es de prueba"*), abrir el flujo en una **ventana de incógnito** e iniciar sesión con una **cuenta compradora de prueba** (o pagar sin sesión personal real activa) utilizando los datos de prueba de Mercado Pago Developers.

| Campo | Valor de prueba |
| --- | --- |
| Número de tarjeta | `5031 7557 3453 0604` |
| Titular | `APRO` (u otro código de estado según el escenario) |
| Documento | `12345678` |
| Vencimiento | `11/30` |
| Código de seguridad (CVV/CCV) | `123` |

Marcas contempladas en el panel de tarjetas de prueba de Mercado Pago Developers: `Mastercard Crédito`, `Visa Crédito`, `American Express Crédito`, `Mastercard Débito` y `Visa Débito`.

Para simular distintos resultados de pago, reemplazar el campo **Titular** por el código correspondiente:

| Código en Titular | Estado simulado | Prioridad |
| --- | --- | --- |
| `APRO` | Pago aprobado | Prioritario |
| `OTHE` | Rechazado por error general | Prioritario |
| `CONT` | Pendiente de pago | Prioritario |
| `CALL` | Rechazado con validación para autorizar | Prioritario |
| `FUND` | Rechazado por importe insuficiente | Estándar |
| `SECU` | Rechazado por código de seguridad inválido | Estándar |
| `EXPI` | Rechazado debido a un problema de fecha de vencimiento | Estándar |
| `FORM` | Rechazado debido a un error de formulario | Estándar |

## Despacho a mostrador y sincronización de pedidos listos (Feature 020)

Módulo implementado para la transición atómica desde la cocina hacia el tablero de despacho en mostrador (`CHF-4.1.3`, `CHF-4.2.3`, `ENC-2.1.1`, `ENC-2.1.2`):

- **Finalización atómica e idempotente en cocina (`CHF-4.1.3`)**: El botón "LISTO" en la Columna 2 del tablero KDS (`/cocina`) invoca `POST /api/v1/kitchen/tickets/{ticketId}/ready-for-pickup`, remueve de inmediato la tarjeta de preparación activa y persiste en una única transacción `KdsTicket.status = READY_FOR_PICKUP` y `Order.status = READY_FOR_PICKUP` con marca temporal coincidente (`ready_at`).
- **Sincronización periódica reactiva y resiliencia offline (`CHF-4.2.3`)**: El tablero de mostrador (`/mostrador`) ejecuta polling silencioso cada 4 segundos (`VITE_COUNTER_POLL_INTERVAL_MS`), calcula el desfase de reloj mediante la cabecera HTTP `Date` y exhibe la insignia no bloqueante `"Sin conexión — Reintentando..."` tras 15 segundos sin respuesta exitosa, preservando el estado de las tarjetas desplegadas.
- **Tablero de mostrador con tarjetas plegables (`ENC-2.1.1`)**: Las tarjetas ingresan cerradas por defecto mostrando número correlativo (`#N`), franja horaria completa (`HH:mm - HH:mm`) y contador progresivo en minutos enteros (`N min`), ordenadas de forma determinista por mayor tiempo de espera (`ready_at ASC`, desempate por `ticket_number ASC`). Soporta despliegue simultáneo y protección de clics interiores (`stopPropagation`).
- **Verificación rápida y exclusión estricta de precios (`ENC-2.1.2`)**: Al desplegar una tarjeta se exhibe el código numérico de seguridad de 4 dígitos (`1000..9999`), nombre completo del comensal, fotografía de perfil con omisión limpia cuando no posee avatar, desglose `[Cantidad]x [Plato]` y contenedor del botón "ENTREGAR PEDIDO", omitiendo todo dato financiero o monetario.

### Endpoints de despacho y mostrador

| Método | Endpoint | Rol / Permiso | Descripción |
| --- | --- | --- | --- |
| `POST` | `/api/v1/kitchen/tickets/{ticketId}/ready-for-pickup` | `ROLE_CHEF`, `ROLE_ADMINISTRADOR` | Transiciona atómicamente e idempotentemente el ticket y la orden a `READY_FOR_PICKUP` con `ready_at` coincidente |
| `GET` | `/api/v1/counter/orders` | `ROLE_ENCARGADO`, `ROLE_ADMINISTRADOR` | Lista las órdenes en `READY_FOR_PICKUP` de la jornada operativa actual ordenadas por `ready_at ASC, ticket_number ASC` sin campos monetarios |
| `GET` | `/api/v1/profile/users/{userId}/avatar` | `ROLE_ENCARGADO`, `ROLE_CHEF`, `ROLE_ADMINISTRADOR` | Transmite el avatar binario del comensal (`Cache-Control: private, max-age=3600`) o responde `404 Not Found` (`ProblemDetail`) |

### Variables de entorno adicionales

- Frontend (`easyeat/frontend/.env.example`):
  - `VITE_API_BASE_URL`: URL base de la API (`/api/v1` por defecto en desarrollo).
  - `VITE_COUNTER_POLL_INTERVAL_MS`: intervalo en milisegundos del polling reactivo del tablero de mostrador (`4000` por defecto).
- Para el recorrido completo de validación de extremo a extremo (12 escenarios operativos), consultar [specs/020-counter-dispatch-ready-orders/quickstart.md](specs/020-counter-dispatch-ready-orders/quickstart.md).

## Despliegue, perfiles de recursos por tier y escalabilidad (Feature 029)

La imagen productiva del backend (`easyeat/backend/Dockerfile`) sigue un diseño 12-Factor inmutable: el mismo artefacto compilado opera con valores por defecto seguros para entornos restringidos de `512 MB` sin swap (`0,1` vCPU) y escala verticalmente mediante variables de entorno hacia instancias pagas (`1–2 GB` y `4+ GB`) sin cambios de código ni reconstrucción.

Características operativas incorporadas:
- **Gobernanza integral de memoria JVM**: reemplaza el techo obsoleto `-XX:MaxRAMPercentage=75.0` por límites explícitos y coordinados sobre heap, metaspace, caché de código, memoria directa y pila por hilo, con expansión POSIX `${VAR:-default}` y sanitización (`unset`) de variables vacías antes de `exec java`.
- **Arranque en frío optimizado con evidencia (`T028`)**: extracción en fase de construcción (`jarmode=tools extract`) y archivo AppCDS (`/app/application.jsa`) cargado con `-Xshare:auto` (degradación limpia ante overrides de GC o memoria en tiers superiores).
- **Sondas de ciclo de vida y apagado ordenado**: `exec java` como `PID 1` con propagación directa de `SIGTERM`, `server.shutdown: graceful` (`20s` por defecto), drenaje del ejecutor `@Async` (`15s`) y sondas públicas `/actuator/health`, `/actuator/health/liveness` y `/actuator/health/readiness` sin exponer métricas internas.
- **Higiene productiva y acotamiento en memoria**: purga proactiva por TTL (`Scheduler.systemScheduler()`) en las 7 cachés Caffeine, tope configurable de `10.000` entradas en `RateLimitingService` (correo e IP) y `PasswordResetService`, exclusión de `UserDetailsServiceAutoConfiguration` y desactivación de JMX, `spring.application.admin` y `hibernate.format_sql` en producción.

### Perfiles de recursos recomendados por tier

| Variable de entorno | Tier 1: `512 MB` (Render Free, `0,1` vCPU) | Tier 2: `1–2 GB` (Railway inicial, `1–2` vCPU) | Tier 3: `4+ GB` (Railway institucional `~20.000` comensales / `4` sedes, `4+` vCPU) |
| --- | --- | --- | --- |
| `JVM_MIN_HEAP` | `64m` | `256m` | `1024m` |
| `JVM_MAX_HEAP` | `176m` | `768m` (1 GB) / `1024m` (2 GB) | `2048m`–`2560m` |
| `JVM_MAX_METASPACE` | `112m` | `192m` | `256m` |
| `JVM_CODE_CACHE` | `32m` | `128m` | `256m` |
| `JVM_DIRECT_MEMORY` | `32m` | `128m` | `256m` |
| `JVM_THREAD_STACK` | `256k` | `512k` | `512k` |
| `JVM_GC_OPTS` | `-XX:+UseSerialGC` | `-XX:+UseG1GC` | `-XX:+UseG1GC` |
| `JVM_HEAP_FREE_OPTS` | `-XX:MinHeapFreeRatio=20 -XX:MaxHeapFreeRatio=40` | `-XX:MinHeapFreeRatio=20 -XX:MaxHeapFreeRatio=40` | `-XX:MinHeapFreeRatio=20 -XX:MaxHeapFreeRatio=40` |
| `JVM_TIERED_STOP_AT_LEVEL` | `1` | `4` | `4` |
| `JVM_CDS_OPTS` | `-Xshare:auto -XX:SharedArchiveFile=/app/application.jsa` | `-Xshare:auto -XX:SharedArchiveFile=/app/application.jsa` | `-Xshare:auto -XX:SharedArchiveFile=/app/application.jsa` |
| `SERVER_TOMCAT_THREADS_MAX` | `20` | `60` | `150` |
| `SERVER_TOMCAT_THREADS_MIN_SPARE` | `4` | `10` | `20` |
| `SERVER_TOMCAT_MAX_CONNECTIONS` | `100` | `400` | `1000` |
| `SERVER_TOMCAT_ACCEPT_COUNT` | `50` | `100` | `200` |
| `SERVER_TOMCAT_CONNECTION_TIMEOUT` | `15s` | `15s` | `15s` |
| `SERVER_TOMCAT_KEEP_ALIVE_TIMEOUT` | `30s` | `45s` | `60s` |
| `SERVER_SHUTDOWN_TIMEOUT` | `20s` | `20s` | `30s` |
| `SPRING_TASK_EXECUTION_POOL_CORE_SIZE` | `2` | `4` | `8` |
| `SPRING_TASK_EXECUTION_POOL_MAX_SIZE` | `4` | `8` | `16` |
| `SPRING_TASK_EXECUTION_POOL_QUEUE_CAPACITY` | `50` | `200` | `500` |
| `SPRING_TASK_EXECUTION_SHUTDOWN_AWAIT_TERMINATION_PERIOD` | `15s` | `15s` | `20s` |
| `SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE` | `5` | `15` | `30` |
| `SPRING_DATASOURCE_HIKARI_MINIMUM_IDLE` | `5` | `10` | `15` |
| `APP_CACHE_USER_SESSION_MAX_SIZE` | `2000` | `10000` | `25000` |
| `APP_SECURITY_RATE_LIMITING_LOGIN_MAX_EMAIL_ENTRIES` | `10000` | `10000` | `25000` |
| `APP_SECURITY_RATE_LIMITING_LOGIN_MAX_IP_ENTRIES` | `10000` | `10000` | `25000` |
| `APP_SECURITY_PASSWORD_RESET_COOLDOWN_MAX_ENTRIES` | `10000` | `10000` | `25000` |

Para la plantilla completa de variables opcionales y sus valores por defecto, consultar `easyeat/backend/.env.example` y [specs/029-backend-resource-efficiency/contracts/01-runtime-resource-governance-contract.md](specs/029-backend-resource-efficiency/contracts/01-runtime-resource-governance-contract.md).

### Criterios arquitectónicos para evolución multi-réplica

Antes de escalar horizontalmente a `N > 1` réplicas simultáneas del backend:

1. **Invalidación distribuida de sesiones y metadatos**: migrar `UserSessionCache`, `BrandingCache` y `OperatingScheduleCache` (o su canal de invalidación) a un almacenamiento o bus compartido (por ejemplo, Redis) para evitar lecturas obsoletas entre réplicas tras revocaciones de sesión o cambios de branding y horarios.
2. **Control de tasa y enfriamiento compartidos**: externalizar los contadores de `RateLimitingService` y `PasswordResetService` a un almacén compartido para que los umbrales (`5` intentos por correo, `50` por IP y `60 s` de enfriamiento) se apliquen de forma global y no multiplicados por `N`.
3. **Medios binarios (`BYTEA`)**: evaluar la migración de `dish_photos`, `restaurant_logos` y `user_photos` hacia almacenamiento de objetos externo (S3/R2) con caché HTTP/CDN cuando la concurrencia de descargas supere el ancho de banda de PostgreSQL.
4. **Presupuesto de conexiones a PostgreSQL**: garantizar que `N × SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE` no exceda el límite `max_connections` del servidor PostgreSQL administrado (o incorporar un pooler compatible con migraciones separadas de Flyway).




