#!/bin/bash

set -e

ROOT_DIR="$(pwd)"
DIR="app/src/main/assets/sing-box"
rm -rf "$DIR"
mkdir -p "$DIR"

get_latest_release() {
  local auth_args=()
  if [ -n "${GITHUB_TOKEN:-}" ]; then
    auth_args=(-H "Authorization: Bearer ${GITHUB_TOKEN}")
  fi
  curl --silent "${auth_args[@]}" "https://api.github.com/repos/$1/releases/latest" | # Get latest release from GitHub api
    grep '"tag_name":' |                                                             # Get tag line
    sed -E 's/.*"([^"]+)".*/\1/'                                                     # Pluck JSON value
}

get_release_published_at() {
  local auth_args=()
  if [ -n "${GITHUB_TOKEN:-}" ]; then
    auth_args=(-H "Authorization: Bearer ${GITHUB_TOKEN}")
  fi
  curl --silent "${auth_args[@]}" "https://api.github.com/repos/$1/releases/tags/$2" |
    grep '"published_at":' |
    head -n 1 |
    sed -E 's/.*"([^"]+)".*/\1/'
}

pushd "$DIR" >/dev/null

####
VERSION_GEOIP=$(get_latest_release "SagerNet/sing-geoip")
echo "VERSION_GEOIP=${VERSION_GEOIP}"
echo -n "$VERSION_GEOIP" > geoip.version.txt
curl -fLSsO "https://github.com/SagerNet/sing-geoip/releases/download/${VERSION_GEOIP}/geoip.db"
xz -9 geoip.db

####
VERSION_GEOSITE=$(get_latest_release "SagerNet/sing-geosite")
echo "VERSION_GEOSITE=${VERSION_GEOSITE}"
echo -n "$VERSION_GEOSITE" > geosite.version.txt
curl -fLSsO "https://github.com/SagerNet/sing-geosite/releases/download/${VERSION_GEOSITE}/geosite.db"
xz -9 geosite.db

popd >/dev/null

#### Built-in curated sing-box .srs rule-sets (blackmatrix7 / anti-AD / v2fly / gfwlist)
RULESET_DIR="app/src/main/assets/ruleset"
rm -rf "$RULESET_DIR"
mkdir -p "$RULESET_DIR"

RULESET_REPO="DustinWin/ruleset_geodata"
RULESET_TAG="sing-box-ruleset"
RULESET_VERSION=$(get_release_published_at "$RULESET_REPO" "$RULESET_TAG")
if [ -z "$RULESET_VERSION" ]; then
  RULESET_VERSION="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
fi
echo "VERSION_RULESET=${RULESET_VERSION}"
echo -n "$RULESET_VERSION" > "${RULESET_DIR}/ruleset.version.txt"

RULESETS=(
  "ads"
  "private"
  "privateip"
  "cn"
  "cnip"
  "gfw"
  "proxy"
  "ai"
  "telegramip"
  "youtube"
  "netflix"
  "disney"
  "tiktok"
  "media"
  "apple-cn"
  "microsoft-cn"
  "google-cn"
  "games-cn"
)

for rs in "${RULESETS[@]}"; do
  url="https://github.com/${RULESET_REPO}/releases/download/${RULESET_TAG}/${rs}.srs"
  dst="${RULESET_DIR}/${rs}.srs"
  echo "Downloading ${rs}.srs..."
  curl -fLSs --retry 3 --retry-delay 2 -o "$dst" "$url"
  magic=$(head -c 3 "$dst" || true)
  if [ "$magic" != "SRS" ]; then
    echo "Error: invalid SRS magic header for ${rs}.srs"
    exit 1
  fi
done

ls -lh "$RULESET_DIR"
