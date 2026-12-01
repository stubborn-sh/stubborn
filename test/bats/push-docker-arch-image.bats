#!/usr/bin/env bats
# Tests for scripts/release/push-docker-arch-image.sh
#
# Stubs `docker` on PATH and records its invocations so we can assert the exact tag/push
# image references without a Docker daemon or registry.

setup() {
	REPO_ROOT="$(cd "$BATS_TEST_DIRNAME/../.." && pwd)"
	SCRIPT="$REPO_ROOT/scripts/release/push-docker-arch-image.sh"
	STUBDIR="$(mktemp -d)"
	CALLS="$STUBDIR/calls.log"
	cat > "$STUBDIR/docker" <<STUB
#!/usr/bin/env bash
echo "\$@" >> "$CALLS"
STUB
	chmod +x "$STUBDIR/docker"
	PATH="$STUBDIR:$PATH"
}

teardown() {
	rm -rf "$STUBDIR"
}

@test "push-docker-arch-image: tags and pushes the arm64 image" {
	run "$SCRIPT" "0.0.1" "arm64"
	[ "$status" -eq 0 ]
	[ "$(sed -n 1p "$CALLS")" = "tag mgrzejszczak/stubborn:0.0.1 mgrzejszczak/stubborn:0.0.1-arm64" ]
	[ "$(sed -n 2p "$CALLS")" = "push mgrzejszczak/stubborn:0.0.1-arm64" ]
}

@test "push-docker-arch-image: tags and pushes the amd64 image" {
	run "$SCRIPT" "1.2.3" "amd64"
	[ "$status" -eq 0 ]
	grep -qx "push mgrzejszczak/stubborn:1.2.3-amd64" "$CALLS"
}

@test "push-docker-arch-image: never pushes the shared version or latest tag" {
	run "$SCRIPT" "1.2.3" "amd64"
	[ "$status" -eq 0 ]
	! grep -qx "push mgrzejszczak/stubborn:1.2.3" "$CALLS"
	! grep -q "latest" "$CALLS"
}

@test "push-docker-arch-image: rejects an unknown architecture" {
	run "$SCRIPT" "1.2.3" "s390x"
	[ "$status" -ne 0 ]
	[[ "$output" == *"Unsupported architecture: s390x"* ]]
	[ ! -f "$CALLS" ]
}

@test "push-docker-arch-image: fails with usage when the architecture is missing" {
	run "$SCRIPT" "1.2.3"
	[ "$status" -ne 0 ]
}
