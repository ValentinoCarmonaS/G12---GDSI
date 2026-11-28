# Feature Specification: Eficiencia de recursos, gobernanza de memoria y escalabilidad 12-Factor del backend

**Feature Branch**: `029-backend-resource-efficiency`  
**Spec Directory**: `specs/029-backend-resource-efficiency`  
**Created**: 28/11/2026  
**Status**: Approved
**Input**: User description: "Resolver de raíz las terminaciones por falta de memoria (>512 MB) en el servicio de backend desplegado en capa gratuita y evolucionar su empaquetado, configuración de ejecución e higiene operativa hacia un diseño SaaS profesional, rápido, eficiente en CPU y memoria, parametrizable sin cambios de código para escalar hoy en Render y mañana en entornos pagos como Railway, sin deuda técnica y con alta cohesión y bajo acoplamiento."

---

## Cumplimiento constitucional de alcance (Principio X — Autorización explícita single-tier)

De conformidad con el Principio X de la constitución del proyecto (Integridad Full-Stack / Vertical Slices), esta especificación cuenta con **autorización humana explícita del responsable del proyecto el 28/11/2026** (sesión de `grill-me`) para ejecutarse exclusivamente en la capa de **backend y empaquetado de despliegue**, dado que:

1. El incidente operativo de agotamiento de memoria (`>512 MB`) y los tiempos de arranque en frío se originan exclusivamente en el contenedor y entorno de ejecución del backend.
2. El comportamiento funcional, las rutas de comunicación, los contratos de intercambio de datos y la experiencia de interfaz de los cuatro roles (`Comensal`, `Encargado del Mostrador`, `Chef` y `Administrador`) permanecen completamente invariantes.
3. Esta especificación enmienda de forma explícita y trazable el contrato de gobernanza de memoria definido previamente en `specs/017-render-deploy-docker` (Principios I y VII), cuyo techo del 75 % para memoria dinámica resultó insuficiente para el consumo real de áreas auxiliares de ejecución bajo un límite físico de 512 MB.

---

## Contexto y diagnóstico del problema

Tras el despliegue productivo del Sprint 6 sobre una instancia de capa gratuita restringida a `512 MB` de memoria RAM (sin memoria de intercambio) y `0,1` vCPU, el servicio de backend sufrió reinicios recurrentes por agotamiento de memoria (`Ran out of memory (used over 512MB)`) acompañados de arranques en frío de entre `205` y `226` segundos.

El diagnóstico controlado mediante reproducción del artefacto productivo bajo límite estricto de `512 MB` sin memoria de intercambio confirmó que no existe una fuga de memoria en las cachés incorporadas en la especificación `028`, sino una combinación de cuatro factores estructurales:

- **Sobredimensionamiento del techo de memoria dinámica**: El contrato anterior asignaba hasta el 75 % del contenedor (`~384 MB`) a memoria dinámica asumiendo que `128 MB` bastaban para toda la memoria auxiliar. La medición directa demostró que la memoria auxiliar en reposo ya consume `~191 MB` y alcanza `~220–250 MB` bajo carga (metadatos de clases, símbolos, código compilado, arenas temporales de compilación con picos de `~53 MB`, hilos y estructuras del sistema operativo). En consecuencia, el conjunto superaba `512 MB` antes de que el recolector de memoria recibiera presión para compactar.
- **Expansión agresiva ante ráfagas cortas**: Ante solicitudes concurrentes con carga útil binaria (por ejemplo, descarga paralela de fotografías de platos de hasta `5 MB`), el conjunto activo crecía de forma transitoria y provocaba expansiones inmediatas de memoria comprometida que llevaban el proceso por encima de `512 MB`, causando terminación abrupta por el sistema operativo sin registro de error en la aplicación.
- **Concurrencia de entrada sin acotar**: El servidor web operaba con su límite por defecto de `200` hilos simultáneos a pesar de disponer de un grupo de `5` conexiones a base de datos, multiplicando el uso de pilas de hilos y carga en vuelo ante ráfagas.
- **Higiene operativa pendiente para producción SaaS**: Se detectaron dos estructuras de control de tasa en memoria sin tope máximo de entradas, inicialización innecesaria de un gestor de credenciales de desarrollo en cada arranque productivo (emitiendo contraseñas temporales en los registros), formateo cosmético de consultas y utilidades de diagnóstico local activas por defecto, y ausencia de apagado ordenado configurado.

---

## Clarifications

### Sesión 28/11/2026 (Grill-Me)

- Q1 (Gobernanza SDD y Principio X): ¿Con qué flujo formalizar esta mejora exclusivamente backend que además redefine el contrato de memoria de Spec `017`? → A: Crear una nueva especificación completa (`029-backend-resource-efficiency`) siguiendo el flujo completo de Spec Kit (`spec` → `plan` → `tasks` → `implement`), registrando autorización explícita single-tier y enmendando el contrato de memoria de Spec `017`.
- Q2 (Estrategia de runtime y arranque en frío): ¿Limitarse a gobernanza de memoria/concurrencia o sumar optimización de empaquetado y carga previa de metadatos para reducir también el arranque en frío? → A: Aplicar el enfoque profesional completo (gobernanza integral parametrizable + optimización de arranque mediante preparación en fase de construcción), validado por medición empírica en contenedor de `512 MB` y `0,1` vCPU; mantener cada técnica únicamente si demuestra ganancia neta sin deuda técnica.
- Q3 (Alcance de higiene SaaS en el código del backend): ¿Qué mejoras operativas incluir junto a la gobernanza de memoria y qué dejar fuera para evitar sobreingeniería? → A: Incluir el acotamiento explícito del tamaño máximo en las cachés de control de tasa, la eliminación del gestor de usuarios de desarrollo y su contraseña generada en registros productivos, y la desactivación por defecto de utilidades locales de diagnóstico y formateo de consultas en producción; mantener el almacenamiento binario actual sin introducir abstracciones prematuras hacia almacenamiento externo de objetos hasta que exista un proveedor contratado.
- Q4 (Perfil de compilación en tiempo de ejecución en 512 MB frente a instancias pagas): ¿Activar por defecto la restricción de compilación de alto consumo de memoria para el perfil de 512 MB? → A: Sí, activarla en los valores por defecto del perfil de `512 MB` (donde ahorra ~40–65 MB de memoria y elimina picos de `~53 MB`) y exponerla de forma totalmente sobreescribible por variable de entorno para reactivar optimización completa al migrar a instancias pagas como Railway.
- Q5 (Contratos heredados, apagado ordenado y perfiles por tier): ¿Actualizar Spec `017`, incorporar apagado ordenado y documentar perfiles por tamaño de instancia? → A: Sí, incluir los tres elementos para garantizar coherencia documental y operación 12-Factor (la compuerta persistente de estrés en `512 MB` se refinó luego en la sesión de clarificación para ejecutarse como validación empírica de cierre sin versionar un script permanente en el repositorio por el momento).

### Session 2026-11-28

- Q: ¿Qué nivel de observabilidad y sondas de salud debe exponerse en producción para despliegues sin downtime en Render y Railway? → A: Mantener expuesto únicamente el punto de salud estándar habilitando sondas de vitalidad (liveness) y disponibilidad (readiness) integradas al ciclo de apagado ordenado, sin exponer métricas internas de forma pública.
- Q: ¿Debe parametrizarse por variable de entorno el tamaño máximo de la caché de sesiones en memoria (hoy fijo en 2.000 entradas) pensando en escalado vertical hacia ~20.000 comensales en Railway? → A: Sí, permitir sobreescribir el tamaño máximo por variable de entorno conservando 2.000 entradas como valor por defecto seguro para 512 MB y habilitando valores mayores (10.000+) en instancias Railway de mayor capacidad sin cambios de código.
- Q: ¿Qué límite máximo por defecto debe imponerse a las estructuras en memoria de control de tasa de acceso (por correo y por IP)? → A: 10.000 entradas por correo electrónico y 10.000 entradas por dirección IP por defecto (< 2 MB en memoria), sobreescribibles mediante variables de entorno.
- Q: ¿Dónde debe ejecutarse la compuerta automatizada persistente de estrés en 512 MB (anteriormente FR-010)? → A: Se excluye del repositorio por el momento (no se versiona script permanente de estrés ni job adicional en CI para evitar mantenimiento prematuro ante una futura migración del almacenamiento de imágenes); la resistencia bajo carga en 512 MB (`SC-001` y `SC-002`) se valida empíricamente durante la verificación de cierre de la especificación, manteniendo versionados únicamente los contratos y pruebas estructurales de Spec `017` y la suite automatizada del backend.
- Q: ¿Deben definirse límites explícitos de tiempo de espera de conexión y keep-alive parametrizables por entorno? → A: Sí, fijar valores por defecto explícitos y parametrizables (`15 s` de tiempo máximo de conexión y `30 s` de keep-alive) para liberar rápidamente sockets lentos o abandonados en `512 MB` y operar en armonía con proxies reversos de Render y Railway.
- Q: ¿Deben incorporarse los hallazgos de la auditoría de memoria retenida (caché pública de enfriamiento de recuperación de contraseña sin tope, expiración perezosa de cachés en memoria y cola sin límite de tareas asíncronas)? → A: Sí, en línea con el objetivo de eficiencia SaaS sin deuda técnica y proyección a escala institucional (~20.000 comensales en 4 sedes): acotar también la caché de recuperación de contraseña (`10.000` entradas por defecto, parametrizable), activar purga proactiva al vencer el TTL en todas las cachés en memoria y acotar el grupo de hilos y la cola de tareas asíncronas con valores por defecto seguros para `512 MB` y sobreescribibles por entorno.

---

## User Scenarios & Testing *(mandatory)*

### User Story 1 — Operación continua y sin reinicios por memoria en entornos de 512 MB (Priority: P1)

Como operador de EasyEat y como usuario final de cualquiera de los cuatro roles (`Comensal`, `Encargado`, `Chef`, `Administrador`), necesito que el servicio de backend opere de forma estable bajo un límite estricto de `512 MB` de memoria RAM incluso durante ráfagas concurrentes de navegación, consulta de catálogos y descarga de imágenes de platos, sin sufrir caídas abruptas por agotamiento de memoria, para garantizar disponibilidad continua del servicio.

**Why this priority**: Es la falla crítica actual en producción que interrumpe el servicio y provoca reinicios consecutivos cada pocos minutos bajo uso real.

**Independent Test**: Puede verificarse de forma independiente ejecutando la imagen empaquetada del backend con un límite estricto de `512 MB` de memoria sin memoria de intercambio contra una base de datos poblada con platos y fotografías de hasta `5 MB`, enviando ráfagas concurrentes de solicitudes autenticadas y descargas de imágenes, y comprobando que el 100 % de las solicitudes finalizan correctamente con cero reinicios y un margen libre medible por debajo de `512 MB`.

**Acceptance Scenarios**:

1. **Given** el servicio de backend empaquetado ejecutándose con su configuración por defecto dentro de un entorno limitado estrictamente a `512 MB` sin memoria de intercambio, **When** finaliza su secuencia de arranque y queda en reposo atendiendo verificaciones de salud, **Then** el consumo residente total se mantiene por debajo de `290 MB` (≤ 57 % del límite).
2. **Given** el servicio operativo dentro del límite estricto de `512 MB`, **When** recibe ráfagas de hasta `40` solicitudes concurrentes que combinan verificación de sesión, catálogo, disponibilidad, identidad visual, franjas horarias y descarga simultánea de fotografías de platos de `5 MB`, **Then** el servicio completa el 100 % de las solicitudes sin errores ni terminaciones por falta de memoria, manteniendo el pico residente por debajo de `430 MB`.
3. **Given** el servicio tras finalizar una ráfaga intensa de tráfico concurrente, **When** el tráfico desciende a nivel normal o reposo, **Then** el gestor de memoria estabiliza el consumo en lugar de retener expansiones crecientes que acerquen el proceso al límite físico en ráfagas posteriores.

---

### User Story 2 — Escalabilidad 12-Factor sin cambios de código ni reconstrucción de imagen (Priority: P1)

Como ingeniero de plataforma que hoy despliega EasyEat en capa gratuita (`512 MB`, CPU fraccional) y en el futuro migrará a una infraestructura paga de mayor capacidad (como Railway con `1` a `4+ GB` de RAM y múltiples núcleos), necesito ajustar presupuestos de memoria, nivel de optimización de ejecución, concurrencia del servidor y tamaño del grupo de conexiones exclusivamente mediante variables de entorno, sin modificar código fuente ni reconstruir la imagen del contenedor, para escalar con cero fricción operativa.

**Why this priority**: Evita quedar atrapado en límites duros de `512 MB` al migrar a infraestructura paga y garantiza una arquitectura SaaS portable desde hoy.

**Independent Test**: Puede verificarse iniciando la misma imagen compilada dos veces sin reconstruirla: primero sin variables de entorno de ajuste (confirmando los valores por defecto seguros para `512 MB`) y luego inyectando variables de entorno correspondientes a una instancia mayor (confirmando que los límites efectivos de memoria, optimización de ejecución, hilos de atención y conexiones se aplican correctamente).

**Acceptance Scenarios**:

1. **Given** la imagen de producción sin variables de entorno de dimensionamiento definidas, **When** el contenedor inicia, **Then** aplica automáticamente los valores por defecto seguros diseñados para operar con holgura dentro de `512 MB` de memoria y CPU restringida.
2. **Given** la misma imagen de producción sin reconstruir, **When** se inyectan variables de entorno de un perfil de instancia mayor (por ejemplo, `2 GB` o `4 GB` de RAM y múltiples núcleos), **Then** el proceso adopta los nuevos presupuestos de memoria, habilita la optimización completa de ejecución y amplía la concurrencia de solicitudes y conexiones conforme a las variables provistas.
3. **Given** un operador que planifica migrar a un entorno pago o crecer en tráfico, **When** consulta la documentación operativa del despliegue, **Then** dispone de perfiles de variables de entorno validados para tres niveles de capacidad (capa gratuita de `512 MB`, instancia paga inicial de `1–2 GB` e instancia paga de `4+ GB`) y de lineamientos claros para una futura evolución multi-réplica.

---

### User Story 3 — Arranque en frío optimizado y apagado ordenado (Priority: P2)

Como usuario que accede a la aplicación tras un período de inactividad y como operador que realiza despliegues continuos o reinicios programados, necesito que el servicio complete su arranque en frío en menor tiempo bajo CPU restringida y que, al recibir una señal de terminación, concluya de forma ordenada las solicitudes en curso antes de cerrarse, para minimizar esperas iniciales y evitar cortes abruptos en operaciones activas.

**Why this priority**: En entornos con apagado automático por inactividad los arranques de más de 3,5 minutos degradan severamente la percepción del producto, y los apagados abruptos durante despliegues pueden interrumpir confirmaciones o consultas en curso.

**Independent Test**: Puede verificarse midiendo el tiempo de arranque en frío de la imagen en un contenedor restringido a `0,1` vCPU y `512 MB` frente a la línea base actual, y enviando una señal estándar de terminación mientras hay solicitudes en ejecución para comprobar que finalizan con respuesta válida y que los recursos de base de datos se cierran limpiamente dentro de la ventana configurada.

**Acceptance Scenarios**:

1. **Given** la imagen empaquetada con optimizaciones de arranque en fase de construcción, **When** el contenedor inicia en frío bajo una restricción de `0,1` vCPU y `512 MB`, **Then** el tiempo hasta quedar listo para atender solicitudes se reduce de forma verificable respecto de la línea base actual sin degradar el margen de memoria.
2. **Given** el servicio procesando solicitudes HTTP activas, **When** la plataforma de despliegue emite una señal estándar de terminación (`SIGTERM`), **Then** el proceso principal recibe directamente la señal, rechaza nuevas conexiones entrantes, completa las solicitudes ya aceptadas dentro de la ventana de drenaje configurada (`20` segundos por defecto) y cierra ordenadamente el grupo de conexiones a la base de datos antes de terminar con código de salida limpio.

---

### User Story 4 — Higiene operativa SaaS y acotamiento de estructuras en memoria (Priority: P2)

Como operador responsable de la seguridad y confiabilidad de un servicio SaaS en producción, necesito que todas las estructuras en memoria expuestas a tráfico externo tengan límites estrictos de cardinalidad y expiración, y que el arranque productivo esté libre de credenciales temporales de desarrollo o utilidades de diagnóstico innecesarias, para reducir superficie de riesgo y consumo ocioso de recursos.

**Why this priority**: Elimina deuda técnica silenciosa, cierra un vector de agotamiento de memoria bajo tráfico malicioso y profesionaliza la telemetría productiva.

**Independent Test**: Puede verificarse mediante pruebas unitarias de saturación sobre el servicio de control de tasa (inyectando decenas de miles de correos e IPs distintos y verificando el techo de entradas) y mediante inspección de la configuración y los registros de arranque en perfil productivo (confirmando ausencia de contraseñas generadas, ausencia de gestión local innecesaria y desactivación del formateo cosmético de consultas).

**Acceptance Scenarios**:

1. **Given** un volumen masivo de intentos fallidos de inicio de sesión provenientes de decenas de miles de direcciones IP o correos electrónicos distintos, **When** el servicio registra dichos intentos en su mecanismo de control de tasa en memoria, **Then** la cantidad de entradas retenidas nunca supera los límites máximos configurados y las entradas vencidas se purgan por expiración temporal, evitando crecimiento ilimitado de memoria.
2. **Given** el servicio iniciándose en configuración de producción, **When** se inspeccionan los registros de inicio y el contexto inicializado, **Then** no se crea ningún almacén de usuarios de desarrollo en memoria, no se emite ninguna contraseña temporal generada en los registros, y las utilidades de administración local y el formateo cosmético de consultas permanecen desactivados (manteniendo las ayudas de depuración únicamente en perfiles locales de desarrollo).

---

### User Story 5 — Coherencia contractual con Spec 017 y guía de escalado (Priority: P2)

Como equipo de ingeniería que trabaja bajo Spec-Driven Development, necesito que los contratos y pruebas heredadas de empaquetado (Spec `017`) reflejen el nuevo modelo de gobernanza parametrizable y queden acompañados de perfiles documentados por tamaño de instancia, para que ninguna modificación futura reintroduzca configuraciones obsoletas propensas a fallas de memoria.

**Why this priority**: Preserva la consistencia entre especificación, contratos y pruebas (Principios I, III y VII) sin introducir scripts de infraestructura acoplados prematuramente al almacenamiento actual de imágenes.

**Independent Test**: Puede verificarse ejecutando la suite completa de pruebas del backend y la verificación contractual de la imagen empaquetada, comprobando que validan el aislamiento, la ejecución sin privilegios y los presupuestos de memoria seguros parametrizables, complementado con una verificación empírica de cierre en contenedor de `512 MB`.

**Acceptance Scenarios**:

1. **Given** la actualización de los artefactos de empaquetado, **When** se ejecutan las pruebas contractuales del contenedor y del servicio, **Then** validan que la imagen mantiene base liviana, usuario sin privilegios, ausencia de código fuente y herramientas de compilación, detección de límites de contenedor y presupuestos de memoria seguros parametrizables (en lugar de exigir el valor obsoleto del 75 %).
2. **Given** la documentación operativa de despliegue actualizada, **When** un ingeniero prepara un despliegue en capa gratuita (`512 MB`) o una migración a infraestructura paga (`1–2 GB` o `4+ GB`), **Then** dispone de perfiles exactos de variables de entorno y criterios claros para una eventual evolución multi-réplica sin ambigüedades.

---

### Edge Cases

- **Recepción simultánea de múltiples cargas o descargas binarias de tamaño máximo (`5 MB`)**: Cuando varios clientes solicitan simultáneamente fotografías de platos o cargan archivos de imagen cercanos al límite de `5 MB`, el tope de hilos de atención y la cola de espera deben regular la concurrencia en vuelo para impedir que los arreglos binarios simultáneos excedan el presupuesto de `512 MB`, respondiendo con degradación controlada (cola o rechazo temporal) antes que una terminación abrupta del contenedor.
- **Sobreescritura parcial o vacía de variables de entorno de despliegue**: Si una plataforma inyecta una variable vacía o no la define, el servicio debe conservar el comportamiento seguro por defecto en lugar de fallar en el arranque o iniciar sin límites de memoria.
- **Tráfico anómalo o escaneo masivo sobre endpoints de autenticación**: Si miles de orígenes distintos envían intentos fallidos de acceso en una misma ventana de tiempo, las estructuras de control de tasa deben evictar entradas antiguas respetando su techo máximo sin degradar la disponibilidad ni agotar memoria, preservando el bloqueo para atacantes activos.
- **Terminación del contenedor durante arranque o con conexiones inactivas**: Si se recibe una señal de terminación cuando no hay solicitudes activas o durante un reinicio rápido, el apagado ordenado debe completarse en pocos segundos sin quedar colgado hasta agotar el tiempo máximo de drenaje.
- **Validación de optimización de arranque sin beneficio medible**: Si la medición controlada en `0,1` vCPU demuestra que la preparación previa de arranque introduce incompatibilidad operativa o no mejora de forma verificable el tiempo de inicio ni el consumo de memoria, el diseño debe permitir mantener el layout más simple sin dejar configuración muerta ni deuda técnica.
- **Clientes lentos o conexiones inactivas retenidas detrás de proxies reversos**: Cuando un cliente o red móvil lenta deja conexiones abiertas sin actividad, los límites de tiempo de espera de conexión (`15 s`) y `keep-alive` (`30 s`) deben cerrar esos sockets de forma determinista para liberar memoria y evitar agotamiento de conexiones concurrentes.
- **Compatibilidad con pruebas de configuración existentes**: La parametrización de concurrencia y conexiones no debe romper los contratos de verificación existentes que inspeccionan los valores numéricos por defecto de la configuración de datos y transporte (Specs `017` y `028`).

---

## Requirements *(mandatory)*

### Functional Requirements

- **FR-001 (Gobernanza integral de memoria por defecto para 512 MB)**: El artefacto empaquetado del backend MUST iniciar por defecto con límites explícitos y coordinados sobre la memoria dinámica principal y las áreas auxiliares de ejecución (metadatos de clases, caché de código, memoria directa y tamaño de pila por hilo), manteniendo el presupuesto combinado dentro del techo físico de `512 MB` con margen de seguridad para el sistema operativo y conexiones cifradas.
- **FR-002 (Regulación de concurrencia, tiempos de conexión y ejecución asíncrona)**: El servicio MUST establecer límites por defecto acotados para el número máximo de hilos de atención simultánea, hilos de reserva, conexiones concurrentes, cola de espera entrante, tiempos máximos de espera de conexión (`15` segundos) y persistencia `keep-alive` (`30` segundos), así como para el grupo de hilos y la capacidad de cola de tareas ejecutadas en segundo plano, dimensionados de manera proporcional al presupuesto de `512 MB` y al tamaño por defecto del grupo de conexiones a la base de datos.
- **FR-003 (Parametrización 12-Factor para escalado sin reconstrucción)**: Los presupuestos de memoria, el nivel de optimización de compilación en tiempo de ejecución, la concurrencia del servidor web, el ejecutor de tareas asíncronas, el dimensionamiento del grupo de conexiones y el límite máximo de entradas de la caché de sesiones activas (por defecto `2.000` entradas) MUST ser sobreescribibles íntegramente mediante variables de entorno en tiempo de despliegue, aplicando los valores seguros para `512 MB` cuando no se provean dichas variables y permitiendo escalar a instancias mayores (como entornos pagos de `1–4+ GB` y múltiples núcleos orientados a instituciones de hasta `~20.000` usuarios en múltiples sedes) sin modificar código ni reconstruir la imagen.
- **FR-004 (Optimización de arranque en frío basada en evidencia)**: El proceso de empaquetado MUST preparar el artefacto en fase de construcción para minimizar el costo de descompresión y carga inicial de metadatos durante arranques en frío, conservando cada optimización únicamente si las pruebas medidas bajo recursos restringidos confirman una reducción real de tiempo de arranque o de memoria residente sin introducir fragilidad operativa.
- **FR-005 (Propagación de señales, sondas de ciclo de vida y apagado ordenado)**: El comando de inicio del contenedor MUST asegurar que el proceso principal del backend reciba directamente las señales del sistema operativo (`SIGTERM`), exponga sondas estándar de vitalidad (`liveness`) y disponibilidad (`readiness`) bajo el punto de salud sin abrir métricas internas públicas, y complete un apagado ordenado con ventana de drenaje configurable (`20` segundos por defecto), marcando el servicio como no disponible para tráfico nuevo, finalizando solicitudes en vuelo y liberando conexiones activas antes de detenerse.
- **FR-006 (Acotamiento estricto y purga proactiva de estructuras en memoria)**: Todas las estructuras en memoria que registran eventos expuestos a tráfico externo —control de tasa de inicio de sesión por correo y por dirección IP, y enfriamiento de solicitudes de recuperación de contraseña— MUST imponer un límite máximo explícito de cardinalidad de `10.000` entradas por defecto en cada estructura (parametrizables mediante variables de entorno) además de su expiración temporal; asimismo, todas las cachés en memoria de la aplicación MUST activar purga proactiva de entradas vencidas para liberar memoria sin depender de tráfico posterior.
- **FR-007 (Higiene de producción y supresión de componentes de desarrollo)**: En configuración productiva por defecto, el backend MUST suprimir la inicialización automática de repositorios de usuarios de desarrollo en memoria y la emisión de contraseñas temporales generadas en los registros de arranque, y MUST mantener desactivadas por defecto las utilidades innecesarias de administración local y el formateo cosmético de sentencias de consulta (preservándolas solo en perfiles de desarrollo local).
- **FR-008 (Invariabilidad funcional y preservación de contratos de negocio y seguridad)**: Todas las optimizaciones MUST preservar intactos los flujos de negocio, permisos de los cuatro roles, rutas, esquemas de respuesta, tiempos de respuesta y cachés coherentes de la especificación `028`, y las garantías de aislamiento de imagen de la especificación `017` (ejecución con usuario no privilegiado, ausencia de código fuente y ausencia de herramientas de compilación en tiempo de ejecución).
- **FR-009 (Enmienda contractual de Spec 017 y guía de escalado por tier)**: Los contratos y pruebas automatizadas de empaquetado heredados de Spec `017` MUST actualizarse para validar el nuevo modelo de gobernanza parametrizable y acotado, complementándose con documentación operativa que especifique configuraciones recomendadas por tamaño de instancia (`512 MB`, `1–2 GB` y `4+ GB`) y criterios arquitectónicos para una eventual transición a escalado horizontal multi-réplica.

### Key Entities

- **Perfil de Gobernanza de Recursos en Tiempo de Ejecución**: Conjunto de parámetros de memoria, optimización de ejecución, concurrencia de entrada y conexiones a datos que define el comportamiento operativo del contenedor para un tier de infraestructura dado (`512 MB` por defecto o valores sobreescritos por variables de entorno en instancias mayores).
- **Entrada de Control de Tasa Acotada**: Registro temporal en memoria asociado a un identificador de correo o dirección de origen que contabiliza intentos fallidos recientes de inicio de sesión o marcas de enfriamiento de recuperación de contraseña bajo políticas simultáneas de expiración temporal con purga proactiva y tamaño máximo de cardinalidad (`10.000` entradas por defecto en cada estructura, parametrizables).
- **Contrato de Imagen Embalada**: Especificación verificable de las propiedades estructurales y de ejecución (usuario no privilegiado, ausencia de artefactos de compilación, gobernanza de memoria parametrizable, propagación de señal de terminación) que toda imagen desplegable debe satisfacer.

---

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001 (Resistencia comprobada bajo límite de 512 MB)**: Al ejecutar la imagen empaquetada con límite estricto de `512 MB` sin memoria de intercambio bajo una prueba de estrés de `800` solicitudes agrupadas en ráfagas de `40` peticiones concurrentes (combinando consultas autenticadas y descargas de imágenes de `5 MB`), el `100 %` de las solicitudes responden con éxito y se registran `0` terminaciones por falta de memoria (`0` reinicios del contenedor).
- **SC-002 (Presupuesto de memoria en reposo y bajo pico de carga)**: Bajo el límite estricto de `512 MB`, el consumo de memoria residente del contenedor en reposo tras el arranque es menor o igual a `290 MB` (≤ 57 % del límite) y el consumo pico durante la prueba de estrés de `SC-001` es menor o igual a `430 MB`, preservando al menos `80 MB` de margen operativo libre.
- **SC-003 (Escalado vertical sin reconstrucción)**: El `100 %` de los parámetros de memoria, optimización de ejecución, concurrencia y tiempos de conexión del servidor, ejecutor de tareas en segundo plano, tamaño del grupo de conexiones y tope de la caché de sesiones activas pueden reconfigurarse exclusivamente mediante variables de entorno sobre la misma imagen compilada, demostrando adaptación verificable a un perfil de instancia mayor sin cambios de código ni nuevo empaquetado.
- **SC-004 (Reducción medible de arranque en frío y apagado limpio)**: Bajo restricción simulada de `0,1` vCPU y `512 MB`, el tiempo de arranque en frío mejora en al menos `20 %` respecto de la línea base sin optimizar medida en condiciones equivalentes en el mismo entorno (y al menos `35 %` —o ganancia adicional verificable sobre la extracción base sin degradar el margen de memoria— si la carga previa de metadatos supera la evaluación empírica); además, las sondas de vitalidad y disponibilidad reportan estado consistente y ante una señal de terminación durante tráfico activo el servicio completa el 100 % de las solicitudes aceptadas y finaliza limpiamente en menos de `20` segundos.
- **SC-005 (Higiene operativa y protección ante saturación)**: En arranque productivo se registran `0` advertencias de contraseñas temporales de desarrollo generadas automáticamente; al someter el control de tasa y el enfriamiento de recuperación de contraseña a `50 000` orígenes distintos, el tamaño retenido en memoria permanece estrictamente menor o igual al límite máximo configurado (`10.000` entradas por defecto en cada estructura) y las entradas vencidas se purgan proactivamente al cumplirse su tiempo de vida; además, la cola de tareas en segundo plano rechaza o acota el exceso de carga al alcanzar su capacidad máxima configurada sin crecimiento ilimitado.
- **SC-006 (Integridad total sin regresiones)**: El `100 %` de las pruebas automatizadas del backend (unitarias, de contrato y de integración) y el `100 %` de las comprobaciones contractuales actualizadas de la imagen empaquetada finalizan en verde sin degradar los criterios de rendimiento ya alcanzados por la especificación `028`.

---

## Assumptions

- **Topología actual y horizonte de migración**: El despliegue inmediato continúa operando en una instancia de capa gratuita (`512 MB` de RAM, `0,1` vCPU, sin memoria de intercambio) conectada a base de datos PostgreSQL administrada externa; la migración futura contemplada apunta a infraestructura paga (como Railway con `1` a `4+ GB` de RAM y múltiples núcleos) capaz de escalar hacia escenarios institucionales multi-sede de `~20.000` comensales registrados sobre la arquitectura de monolito modular.
- **Límites de escalado horizontal documentados fuera de alcance inmediato**: El almacenamiento distribuido de sesiones/cachés (por ejemplo, Redis) y la migración de archivos binarios (`BYTEA`) hacia almacenamiento de objetos externo (S3/R2) quedan deliberadamente fuera de implementación en esta especificación para evitar sobreingeniería prematura, documentándose como hoja de ruta clara cuando se adopte despliegue multi-réplica.
- **Sin cambios en el esquema de base de datos ni en el cliente web**: No se requieren nuevas migraciones de esquema de base de datos ni modificaciones en el frontend.
- **Preservación de contratos de pruebas existentes**: Los valores numéricos por defecto de conexiones a base de datos y compresión de transporte establecidos en `017` y `028` se preservan para mantener compatibilidad total con las pruebas existentes, habilitando su sobreescritura en producción mediante el enlace estándar de variables de entorno del entorno de ejecución.
- **Alcance exclusivo sobre el backend**: Conforme a la autorización explícita de Principio X otorgada el 28/11/2026, todos los cambios y verificaciones se limitan al backend, su empaquetado y sus artefactos contractuales de despliegue.
