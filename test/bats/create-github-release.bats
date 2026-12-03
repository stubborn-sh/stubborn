#!/usr/bin/env bats
# Tests for scripts/release/create-github-release.sh

setup() {
	REPO_ROOT="$(cd "$BATS_TEST_DIRNAME/../.." && pwd)"
	SCRIPT="$REPO_ROOT/scripts/release/create-github-release.sh"
	TMP="$(mktemp -d)"
	cd "$TMP"

	mkdir -p broker/target stub-runner/target bin
	echo broker >broker/target/stubborn-broker-1.2.3-exec.jar
	echo stub-runner >stub-runner/target/stubborn-stub-runner-1.2.3-exec.jar

	# Stub gh: `release view` succeeds only when GH_RELEASE_EXISTS=true; every other call
	# is recorded, one line per call.
	cat >bin/gh <<-'STUB'
		#!/usr/bin/env bash
		if [ "$1 $2" = "release view" ]; then
			[ "${GH_RELEASE_EXISTS:-false}" = true ]
			exit
		fi
		printf '%s\n' "$*" >>"$GH_CALLS"
	STUB
	chmod +x bin/gh
	export PATH="$TMP/bin:$PATH"
	export GH_CALLS="$TMP/calls"
}

teardown() {
	cd "$REPO_ROOT"
	rm -rf "$TMP"
}

@test "create-github-release: creates the release with both runnable jars and their checksums" {
	run "$SCRIPT" 1.2.3
	[ "$status" -eq 0 ]

	grep -q "^release create v1.2.3 " "$GH_CALLS"
	grep -q "broker/target/stubborn-broker-1.2.3-exec.jar" "$GH_CALLS"
	grep -q "stub-runner/target/stubborn-stub-runner-1.2.3-exec.jar" "$GH_CALLS"
	grep -q "stubborn-1.2.3-checksums.txt" "$GH_CALLS"

	# one line per jar, by file name, with the real SHA-256
	[ "$(wc -l <stubborn-1.2.3-checksums.txt)" -eq 2 ]
	grep -q "$(sha256sum <broker/target/stubborn-broker-1.2.3-exec.jar | cut -d' ' -f1)  stubborn-broker-1.2.3-exec.jar" \
		stubborn-1.2.3-checksums.txt
	grep -q "$(sha256sum <stub-runner/target/stubborn-stub-runner-1.2.3-exec.jar | cut -d' ' -f1)  stubborn-stub-runner-1.2.3-exec.jar" \
		stubborn-1.2.3-checksums.txt
}

@test "create-github-release: refreshes the assets of an existing release" {
	GH_RELEASE_EXISTS=true run "$SCRIPT" 1.2.3
	[ "$status" -eq 0 ]
	[[ "$output" == *"already exists"* ]]

	grep -q "^release upload v1.2.3 .*stubborn-broker-1.2.3-exec.jar .*stubborn-stub-runner-1.2.3-exec.jar .*stubborn-1.2.3-checksums.txt --clobber" \
		"$GH_CALLS"
	! grep -q "release create" "$GH_CALLS"
}

@test "create-github-release: fails before publishing when a runnable jar is missing" {
	rm stub-runner/target/stubborn-stub-runner-1.2.3-exec.jar

	run "$SCRIPT" 1.2.3
	[ "$status" -eq 1 ]
	[[ "$output" == *"Expected exec jar not found: stub-runner/target/stubborn-stub-runner-1.2.3-exec.jar"* ]]
	[ ! -f "$GH_CALLS" ]
}

@test "create-github-release: requires a version" {
	run "$SCRIPT"
	[ "$status" -ne 0 ]
	[[ "$output" == *"Usage: create-github-release.sh <version>"* ]]
}
