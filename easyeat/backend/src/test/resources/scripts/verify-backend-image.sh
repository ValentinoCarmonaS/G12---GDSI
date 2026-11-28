#!/usr/bin/env sh
# ==============================================================================
# verify-backend-image.sh
# Verificación automatizada del contrato de imagen Docker del Backend
#
# Trazabilidad:
# - Spec 017 (preservado): Inv-Img-01, Inv-Img-02, Inv-Img-04
# - Spec 029 (enmienda): FR-001, FR-003, FR-004, FR-005, FR-008, FR-009, SC-003, SC-006
# - Contrato: specs/029-backend-resource-efficiency/contracts/02-packaged-image-contract.md
# - Invariantes: Inv-Img-01, Inv-Img-02, Inv-Img-03-v2, Inv-Img-04, Inv-Img-05
# ==============================================================================

set -e

IMAGE_NAME="${1:-easyeat-backend:029}"
DOCKERFILE_PATH="${2:-easyeat/backend/Dockerfile}"

echo "=============================================================================="
echo "Iniciando verificación del contrato de imagen Docker del backend: ${IMAGE_NAME}"
echo "=============================================================================="

# 1. Verificar existencia del Dockerfile
if [ ! -f "${DOCKERFILE_PATH}" ]; then
  echo "[-] ERROR: No se encontró el Dockerfile en ${DOCKERFILE_PATH}" >&2
  exit 1
fi
echo "[+] OK: Dockerfile encontrado en ${DOCKERFILE_PATH}"

# 2. Verificar etapas Alpine, usuario easyeat y ausencia de MaxRAMPercentage=75.0 en Dockerfile
grep -E "FROM[[:space:]]+maven:3\.9\.9-eclipse-temurin-21-alpine" "${DOCKERFILE_PATH}" >/dev/null || {
  echo "[-] ERROR: Dockerfile debe declarar la etapa build base maven:3.9.9-eclipse-temurin-21-alpine" >&2
  exit 1
}
grep -E "FROM[[:space:]]+eclipse-temurin:21-jre-alpine" "${DOCKERFILE_PATH}" >/dev/null || {
  echo "[-] ERROR: Dockerfile debe declarar la etapa runtime base eclipse-temurin:21-jre-alpine" >&2
  exit 1
}
grep -E "USER[[:space:]]+easyeat" "${DOCKERFILE_PATH}" >/dev/null || {
  echo "[-] ERROR: Dockerfile debe declarar la conmutación al usuario sin privilegios 'USER easyeat'" >&2
  exit 1
}
if grep -q -- "-XX:MaxRAMPercentage=75.0" "${DOCKERFILE_PATH}"; then
  echo "[-] ERROR: Dockerfile NO debe contener el techo obsoleto -XX:MaxRAMPercentage=75.0 (enmienda Spec 029)" >&2
  exit 1
fi
echo "[+] OK: Dockerfile declara etapas Alpine, usuario easyeat y omite el techo obsoleto del 75%"

# 3. Inspección del usuario de ejecución del contenedor (Inv-Img-02)
echo "[*] Verificando usuario de ejecución no-root en el contenedor..."
CONTAINER_USER=$(docker run --rm --entrypoint whoami "${IMAGE_NAME}" | tr -d '\r\n[:space:]')
if [ "${CONTAINER_USER}" != "easyeat" ]; then
  echo "[-] ERROR: El usuario del contenedor es '${CONTAINER_USER}', se esperaba 'easyeat'" >&2
  exit 1
fi
echo "[+] OK: Proceso ejecutándose bajo usuario no privilegiado: ${CONTAINER_USER}"

# 4. Inspección de ausencia de código fuente .java en el contenedor (Inv-Img-01)
echo "[*] Verificando ausencia total de código fuente (.java)..."
JAVA_FILES_COUNT=$(docker run --rm --entrypoint sh "${IMAGE_NAME}" -c "find / -name '*.java' 2>/dev/null | wc -l" | tr -d '\r\n[:space:]')
if [ "${JAVA_FILES_COUNT}" -ne 0 ]; then
  echo "[-] ERROR: Se encontraron ${JAVA_FILES_COUNT} archivos .java dentro del contenedor de runtime" >&2
  exit 1
fi
echo "[+] OK: Cero archivos .java en el contenedor de runtime (encontrados: 0)"

# 5. Inspección de ausencia de herramientas de compilación maven (Inv-Img-01)
echo "[*] Verificando ausencia de herramientas de compilación (mvn)..."
if docker run --rm --entrypoint which "${IMAGE_NAME}" mvn >/dev/null 2>&1; then
  echo "[-] ERROR: La herramienta de compilación 'mvn' no debe existir en la imagen de runtime" >&2
  exit 1
fi
echo "[+] OK: 'mvn' no está presente en la imagen de runtime"

# 6. Inspección de artefactos extraídos y AppCDS en runtime (FR-004, T028)
echo "[*] Verificando artefactos extraídos (/app/app.jar, /app/lib/) y archivo AppCDS (/app/application.jsa)..."
docker run --rm --entrypoint sh "${IMAGE_NAME}" -c "test -f /app/app.jar && test -d /app/lib && test -f /app/application.jsa" || {
  echo "[-] ERROR: Faltan artefactos esperados en /app (/app/app.jar, /app/lib/ o /app/application.jsa)" >&2
  exit 1
}
echo "[+] OK: Artefactos /app/app.jar, /app/lib/ y /app/application.jsa presentes en la imagen"

# 7. Inspección de ENTRYPOINT: exec java (PID 1), gobernanza 12-Factor y ausencia de 75% (Inv-Img-03-v2, Inv-Img-05)
echo "[*] Verificando ENTRYPOINT parametrizable 12-Factor y propagación de señales..."
ENTRYPOINT_JSON=$(docker inspect --format='{{json .Config.Entrypoint}}' "${IMAGE_NAME}")
echo "ENTRYPOINT detectado: ${ENTRYPOINT_JSON}"

if echo "${ENTRYPOINT_JSON}" | grep -q -- "-XX:MaxRAMPercentage=75.0"; then
  echo "[-] ERROR: ENTRYPOINT NO debe contener el techo obsoleto -XX:MaxRAMPercentage=75.0" >&2
  exit 1
fi

for token in \
  "exec java" \
  "unset" \
  "-XX:+UseContainerSupport" \
  "-XX:+ExitOnOutOfMemoryError" \
  "JVM_MIN_HEAP:-64m" \
  "JVM_MAX_HEAP:-176m" \
  "JVM_MAX_METASPACE:-112m" \
  "JVM_CODE_CACHE:-32m" \
  "JVM_DIRECT_MEMORY:-32m" \
  "JVM_THREAD_STACK:-256k" \
  "JVM_GC_OPTS:--XX:+UseSerialGC" \
  "JVM_HEAP_FREE_OPTS:--XX:MinHeapFreeRatio=20 -XX:MaxHeapFreeRatio=40" \
  "JVM_TIERED_STOP_AT_LEVEL:-1" \
  "JVM_CDS_OPTS:--Xshare:auto -XX:SharedArchiveFile=/app/application.jsa" \
  "JVM_EXTRA_OPTS:-" \
  "/app/app.jar"; do
  echo "${ENTRYPOINT_JSON}" | grep -q -- "${token}" || {
    echo "[-] ERROR: Token contractual '${token}' no encontrado en ENTRYPOINT" >&2
    exit 1
  }
done
echo "[+] OK: ENTRYPOINT cumple gobernanza 12-Factor 512 MB, AppCDS (-Xshare:auto) y exec java (PID 1)"

# 8. Verificación de sobreescritura efectiva por variables de entorno y fallback ante vacías sin reconstruir (SC-003)
echo "[*] Verificando resolución efectiva de variables de entorno sobre la misma imagen..."
ENTRYPOINT_SCRIPT=$(docker inspect --format='{{index .Config.Entrypoint 2}}' "${IMAGE_NAME}")
DRY_RUN_SCRIPT=$(printf '%s' "${ENTRYPOINT_SCRIPT}" | sed 's/exec java /echo java /')

DEFAULT_CMD=$(docker run --rm \
  -e JVM_MAX_HEAP="" \
  -e JVM_TIERED_STOP_AT_LEVEL="" \
  -e SERVER_TOMCAT_THREADS_MAX="" \
  --entrypoint sh "${IMAGE_NAME}" -c "${DRY_RUN_SCRIPT}")
echo "Comando efectivo (defaults / vacías): ${DEFAULT_CMD}"

echo "${DEFAULT_CMD}" | grep -q -- "-Xmx176m" || {
  echo "[-] ERROR: Fallback ante JVM_MAX_HEAP='' no resolvió -Xmx176m" >&2
  exit 1
}
echo "${DEFAULT_CMD}" | grep -q -- "-XX:TieredStopAtLevel=1" || {
  echo "[-] ERROR: Fallback ante JVM_TIERED_STOP_AT_LEVEL='' no resolvió -XX:TieredStopAtLevel=1" >&2
  exit 1
}
echo "${DEFAULT_CMD}" | grep -q -- "-XX:+UseSerialGC" || {
  echo "[-] ERROR: Default JVM_GC_OPTS no resolvió -XX:+UseSerialGC" >&2
  exit 1
}

OVERRIDE_CMD=$(docker run --rm \
  -e JVM_MIN_HEAP=256m \
  -e JVM_MAX_HEAP=1024m \
  -e JVM_MAX_METASPACE=192m \
  -e JVM_GC_OPTS="-XX:+UseG1GC" \
  -e JVM_TIERED_STOP_AT_LEVEL=4 \
  --entrypoint sh "${IMAGE_NAME}" -c "${DRY_RUN_SCRIPT}")
echo "Comando efectivo (override Tier 2): ${OVERRIDE_CMD}"

for expected in "-Xms256m" "-Xmx1024m" "-XX:MaxMetaspaceSize=192m" "-XX:+UseG1GC" "-XX:TieredStopAtLevel=4"; do
  echo "${OVERRIDE_CMD}" | grep -q -- "${expected}" || {
    echo "[-] ERROR: Override Tier 2 no reflejó '${expected}' en el comando efectivo" >&2
    exit 1
  }
done
echo "[+] OK: Sobreescritura por variables de entorno y fallback seguro verificados sin reconstrucción"

echo "=============================================================================="
echo "[+] CONTRATO DE IMAGEN DOCKER BACKEND VALIDADO EXITOSAMENTE (100% OK)"
echo "=============================================================================="
