#!/usr/bin/env bash
# Join the per-architecture broker images into multi-arch manifests and check them.
#
# push-docker-arch-image.sh pushes mgrzejszczak/stubborn:<version>-amd64 and
# :<version>-arm64. This creates the :<version> and :latest manifest lists pointing at
# both, straight on the registry (no local pull), then reads :<version> back and fails
# unless both platforms are listed, so a publish cannot silently ship one architecture.
# A -SNAPSHOT version never moves :latest, so a snapshot cannot become the default pull.
# `docker login` happens in a preceding workflow step.
#
# Usage: publish-docker-manifest.sh <version>
set -euo pipefail

VERSION="${1:?Usage: publish-docker-manifest.sh <version>}"

REPOSITORY="mgrzejszczak/stubborn"
ARCHES=(amd64 arm64)

sources=()
for arch in "${ARCHES[@]}"; do
	sources+=("${REPOSITORY}:${VERSION}-${arch}")
done

tags=("${VERSION}")
if [[ "${VERSION}" != *-SNAPSHOT ]]; then
	tags+=(latest)
fi

tag_args=()
for tag in "${tags[@]}"; do
	tag_args+=(--tag "${REPOSITORY}:${tag}")
done

docker buildx imagetools create "${tag_args[@]}" "${sources[@]}"

manifest="$(docker buildx imagetools inspect "${REPOSITORY}:${VERSION}")"
echo "${manifest}"

missing=()
for arch in "${ARCHES[@]}"; do
	# An arm64 entry may carry a variant (linux/arm64/v8), so allow one after the arch.
	if ! grep -Eq "Platform:[[:space:]]*linux/${arch}(/[^[:space:]]+)?\$" <<<"${manifest}"; then
		missing+=("linux/${arch}")
	fi
done

if [[ ${#missing[@]} -gt 0 ]]; then
	echo "${REPOSITORY}:${VERSION} is missing platform(s): ${missing[*]}" >&2
	exit 1
fi

echo "Published ${REPOSITORY} (${tags[*]}) for: ${ARCHES[*]/#/linux/}"
