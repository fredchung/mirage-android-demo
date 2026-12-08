#!/usr/bin/env bash
set -euo pipefail

# Downloads official pinned Cactus Compute 4.2.2 Android runtime binaries (Apache-2.0)
# and the 21.6 MB 2-bit quantized Mirage vision weights (mirage.cact).

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ENGINE_VERSION="4.2.2"
ENGINE_BASE="https://huggingface.co/Cactus-Compute/cactus/resolve/main/releases/${ENGINE_VERSION}"
MIRAGE_REV="76c1e9e53381aca8fc3843c636216c96ff220122"
MIRAGE_URL="https://huggingface.co/Cactus-Compute/mirage/resolve/${MIRAGE_REV}/mirage.cact"
MIRAGE_SHA256="4249a0f7515272ff76b9414bec17d7e7daf84b15b66c7fb4f17fce1e66f9f237"

mkdir -p "${ROOT_DIR}/app/src/main/cpp/include" \
         "${ROOT_DIR}/app/src/main/cpp/prebuilt/arm64-v8a" \
         "${ROOT_DIR}/app/src/main/cpp/prebuilt/armeabi-v7a" \
         "${ROOT_DIR}/app/src/main/assets"

echo "Downloading cactus.h (${ENGINE_VERSION})..."
curl -fSL "${ENGINE_BASE}/android-arm64/cactus.h" -o "${ROOT_DIR}/app/src/main/cpp/include/cactus.h"

echo "Downloading Android arm64-v8a libcactus.a (${ENGINE_VERSION})..."
curl -fSL "${ENGINE_BASE}/android-arm64/libcactus.a" -o "${ROOT_DIR}/app/src/main/cpp/prebuilt/arm64-v8a/libcactus.a"

echo "Downloading Android armeabi-v7a libcactus.a (${ENGINE_VERSION})..."
curl -fSL "${ENGINE_BASE}/android-armv7/libcactus.a" -o "${ROOT_DIR}/app/src/main/cpp/prebuilt/armeabi-v7a/libcactus.a"

WEIGHTS_PATH="${ROOT_DIR}/app/src/main/assets/mirage.cact"
echo "Downloading mirage.cact (~21.6 MB)..."
curl -fSL "${MIRAGE_URL}" -o "${WEIGHTS_PATH}"

echo "${MIRAGE_SHA256}  ${WEIGHTS_PATH}" | sha256sum -c -
echo "All Cactus Mirage Android artifacts downloaded and verified."
