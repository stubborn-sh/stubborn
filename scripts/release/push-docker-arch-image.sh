#!/usr/bin/env bash
# Push the broker image built on this runner as its architecture-specific tag.
#
# The Spring Boot build-image step (publish-docker.yml) produces
# mgrzejszczak/stubborn:<version> for the runner's architecture. This re-tags it
# <version>-<arch> and pushes only that tag; publish-docker-manifest.sh later joins the
# per-arch tags into the multi-arch <version> and latest manifests. `docker login`
# happens in a preceding workflow step.
#
# Usage: push-docker-arch-image.sh <version> <amd64|arm64>
set -euo pipefail

VERSION="${1:?Usage: push-docker-arch-image.sh <version> <amd64|arm64>}"
ARCH="${2:?Usage: push-docker-arch-image.sh <version> <amd64|arm64>}"

case "${ARCH}" in
	amd64 | arm64) ;;
	*)
		echo "Unsupported architecture: ${ARCH} (expected amd64 or arm64)" >&2
		exit 1
		;;
esac

REPOSITORY="mgrzejszczak/stubborn"

docker tag "${REPOSITORY}:${VERSION}" "${REPOSITORY}:${VERSION}-${ARCH}"
docker push "${REPOSITORY}:${VERSION}-${ARCH}"
