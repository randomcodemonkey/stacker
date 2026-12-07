#!/usr/bin/env sh
# Build the stacker image.
#
#   ./build.sh [tag] [platform]
#
# tag       image tag, default "latest"
# platform  docker platform, default the host architecture (linux/amd64 on x86_64)
#
# IMAGE overrides the image name (default "stacker").
set -eu

tag="${1:-latest}"
platform="${2:-linux/$(uname -m | sed 's|x86_64|amd64|; s|aarch64|arm64|; s|armv7l|arm/v7|')}"
image="${IMAGE:-stacker}"

cd "$(dirname "$0")"
version="$(sed -n 's|^    <version>\(.*\)</version>|\1|p' pom.xml | head -1)"
commit="$(git rev-parse --short HEAD 2>/dev/null || echo unknown)"

echo "Building $image:$tag for $platform ($version $commit)"
docker build --platform "$platform" \
  --build-arg "STACKER_VERSION=$version" \
  --build-arg "STACKER_COMMIT=$commit" \
  -t "$image:$tag" .
