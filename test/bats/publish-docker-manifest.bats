#!/usr/bin/env bats
# Tests for scripts/release/publish-docker-manifest.sh
#
# Stubs `docker` on PATH: it records every invocation and answers
# `buildx imagetools inspect` with the platforms listed in $PLATFORMS, so we can assert
# the manifest references and the platform check without a registry.

setup() {
	REPO_ROOT="$(cd "$BATS_TEST_DIRNAME/../.." && pwd)"
	SCRIPT="$REPO_ROOT/scripts/release/publish-docker-manifest.sh"
	STUBDIR="$(mktemp -d)"
	CALLS="$STUBDIR/calls.log"
	cat > "$STUBDIR/docker" <<STUB
#!/usr/bin/env bash
echo "\$@" >> "$CALLS"
if [ "\$1 \$2 \$3" = "buildx imagetools inspect" ]; then
	echo "Name:      \$4"
	echo "MediaType: application/vnd.oci.image.index.v1+json"
	echo "Manifests:"
	for platform in \$PLATFORMS; do
		echo "  Name:        \$4@sha256:0000"
		echo "  Platform:    \$platform"
	done
fi
STUB
	chmod +x "$STUBDIR/docker"
	PATH="$STUBDIR:$PATH"
	export PLATFORMS="linux/amd64 linux/arm64"
}

teardown() {
	rm -rf "$STUBDIR"
}

@test "publish-docker-manifest: creates version and latest from both arch images" {
	run "$SCRIPT" "0.0.1"
	[ "$status" -eq 0 ]
	grep -qx "buildx imagetools create --tag mgrzejszczak/stubborn:0.0.1 --tag mgrzejszczak/stubborn:latest mgrzejszczak/stubborn:0.0.1-amd64 mgrzejszczak/stubborn:0.0.1-arm64" "$CALLS"
}

@test "publish-docker-manifest: inspects the version manifest after creating it" {
	run "$SCRIPT" "0.0.1"
	[ "$status" -eq 0 ]
	[ "$(sed -n 2p "$CALLS")" = "buildx imagetools inspect mgrzejszczak/stubborn:0.0.1" ]
}

@test "publish-docker-manifest: fails when arm64 is missing from the manifest" {
	PLATFORMS="linux/amd64"
	run "$SCRIPT" "0.0.1"
	[ "$status" -ne 0 ]
	[[ "$output" == *"missing platform(s): linux/arm64"* ]]
}

@test "publish-docker-manifest: accepts an arm64 entry listed with its v8 variant" {
	PLATFORMS="linux/amd64 linux/arm64/v8"
	run "$SCRIPT" "0.0.1"
	[ "$status" -eq 0 ]
}

@test "publish-docker-manifest: does not count 32-bit arm as arm64" {
	PLATFORMS="linux/amd64 linux/arm/v7"
	run "$SCRIPT" "0.0.1"
	[ "$status" -ne 0 ]
}

@test "publish-docker-manifest: fails with usage when no argument" {
	run "$SCRIPT"
	[ "$status" -ne 0 ]
}

@test "publish-docker-manifest: a snapshot never moves latest" {
	run "$SCRIPT" "1.2.3-SNAPSHOT"
	[ "$status" -eq 0 ]
	[ "$(sed -n 1p "$CALLS")" = "buildx imagetools create --tag mgrzejszczak/stubborn:1.2.3-SNAPSHOT mgrzejszczak/stubborn:1.2.3-SNAPSHOT-amd64 mgrzejszczak/stubborn:1.2.3-SNAPSHOT-arm64" ]
	[[ "$output" != *"latest"* ]]
}
