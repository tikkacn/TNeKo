#!/usr/bin/env bash
set -euo pipefail

source "buildScript/init/env.sh"

XRAY_VERSION="${XRAY_VERSION:-v26.11.9}"
MIERU_VERSION="${MIERU_VERSION:-v3.40.0}"

OUT_DIR="${SRC_ROOT}/app/executableSo"
WORK_DIR="${SRC_ROOT}/.plugin_build"

rm -rf "$OUT_DIR"
mkdir -p "$WORK_DIR" "$OUT_DIR/arm64-v8a" "$OUT_DIR/armeabi-v7a" "$OUT_DIR/x86" "$OUT_DIR/x86_64"

build_all_abis() {
  local src_dir="$1"
  local pkg="$2"
  local out_name="$3"
  local extra_tags="${4:-}"

  local abis=("arm64-v8a" "armeabi-v7a" "x86" "x86_64")
  for abi in "${abis[@]}"; do
    local goarch="" goarm="" cc="" strip_bin=""
    case "$abi" in
      arm64-v8a)
        goarch="arm64"
        cc="$ANDROID_ARM64_CC"
        strip_bin="$ANDROID_ARM64_STRIP"
        ;;
      armeabi-v7a)
        goarch="arm"
        goarm="7"
        cc="$ANDROID_ARM_CC"
        strip_bin="$ANDROID_ARM_STRIP"
        ;;
      x86)
        goarch="386"
        cc="$ANDROID_X86_CC"
        strip_bin="$ANDROID_X86_STRIP"
        ;;
      x86_64)
        goarch="amd64"
        cc="$ANDROID_X86_64_CC"
        strip_bin="$ANDROID_X86_64_STRIP"
        ;;
    esac

    local dst="${OUT_DIR}/${abi}/${out_name}"
    echo ">> Building ${out_name} for ${abi} (GOOS=android GOARCH=${goarch})..."
    pushd "$src_dir" >/dev/null
    env \
      GOOS=android \
      GOARCH="$goarch" \
      ${goarm:+GOARM="$goarm"} \
      GO386=softfloat \
      CGO_ENABLED=1 \
      CC="$cc" \
      CGO_LDFLAGS="-Wl,-z,max-page-size=16384" \
      go build -v -trimpath \
      ${extra_tags:+-tags "$extra_tags"} \
      -ldflags="-checklinkname=0 -s -w -buildid=" \
      -o "$dst" \
      "$pkg"
    popd >/dev/null

    if [ -x "$strip_bin" ]; then
      "$strip_bin" --strip-unneeded "$dst" || true
    fi
    ls -lh "$dst"
  done
}

# 1. Xray-core (built-in libxray.so for XHTTP / VLESS Encryption)
XRAY_DIR="${WORK_DIR}/Xray-core"
if [ ! -d "$XRAY_DIR" ]; then
  git clone --depth 1 --branch "$XRAY_VERSION" https://github.com/XTLS/Xray-core.git "$XRAY_DIR"
else
  git -C "$XRAY_DIR" fetch --depth 1 origin tag "$XRAY_VERSION"
  git -C "$XRAY_DIR" checkout -f "$XRAY_VERSION"
fi
build_all_abis "$XRAY_DIR" "./main" "libxray.so"

# 2. Mieru v3 (built-in libmieru.so with native Android MIERU_PROTECT_PATH support)
MIERU_DIR="${WORK_DIR}/mieru"
if [ ! -d "$MIERU_DIR" ]; then
  git clone --depth 1 --branch "$MIERU_VERSION" https://github.com/enfein/mieru.git "$MIERU_DIR"
else
  git -C "$MIERU_DIR" fetch --depth 1 origin tag "$MIERU_VERSION"
  git -C "$MIERU_DIR" checkout -f "$MIERU_VERSION"
fi
build_all_abis "$MIERU_DIR" "./cmd/mieru" "libmieru.so"

rm -rf "$WORK_DIR"
echo ">> Built-in plugins ready in ${OUT_DIR}"
