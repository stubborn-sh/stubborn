#!/usr/bin/env bash
#
# Create the GitHub Release for a just-pushed release tag, uploading the runnable
# broker and stub runner exec JARs and a SHA-256 checksums file as release assets, with
# a short "how to run" header prepended to the auto-generated notes.
#
# The runnable JARs are not deployed to Maven Central (they counted against the
# organization's monthly release size limit): this release is where they are published.
# They are expected at
#   broker/target/stubborn-broker-<version>-exec.jar           (mvn package -pl broker)
#   stub-runner/target/stubborn-stub-runner-<version>-exec.jar (mvn package -pl stub-runner)
# Requires the GH_TOKEN environment variable (set by the workflow).
#
# Usage: create-github-release.sh <version>
#
set -euo pipefail

VERSION="${1:?Usage: create-github-release.sh <version>}"

BROKER_JAR="${BROKER_JAR:-broker/target/stubborn-broker-${VERSION}-exec.jar}"
STUB_RUNNER_JAR="${STUB_RUNNER_JAR:-stub-runner/target/stubborn-stub-runner-${VERSION}-exec.jar}"
for jar in "$BROKER_JAR" "$STUB_RUNNER_JAR"; do
	if [ ! -f "$jar" ]; then
		echo "::error::Expected exec jar not found: $jar" >&2
		exit 1
	fi
done

# SHA-256 checksums for the uploaded assets (basenames only, so the file reads cleanly).
CHECKSUMS="stubborn-${VERSION}-checksums.txt"
: >"$CHECKSUMS"
for jar in "$BROKER_JAR" "$STUB_RUNNER_JAR"; do
	(cd "$(dirname "$jar")" && sha256sum "$(basename "$jar")") >>"$CHECKSUMS"
done

# "How to run" header, prepended to the auto-generated release notes.
NOTES_FILE="$(mktemp)"
cat >"$NOTES_FILE" <<EOF
## Run the broker

Docker:

\`\`\`bash
docker pull mgrzejszczak/stubborn:${VERSION}
docker run -p 8080:8080 mgrzejszczak/stubborn:${VERSION}
\`\`\`

Standalone JAR (attached below):

\`\`\`bash
java -jar stubborn-broker-${VERSION}-exec.jar
\`\`\`

## Run the stub runner

Standalone JAR (attached below):

\`\`\`bash
java -jar stubborn-stub-runner-${VERSION}-exec.jar
\`\`\`

Maven artifacts: [Maven Central](https://central.sonatype.com/namespace/sh.stubborn) &middot; NPM packages: [@stubborn-sh](https://www.npmjs.com/org/stubborn-sh)
EOF

# Idempotent: this script is also dispatchable on its own (publish-github-release.yml),
# so a re-run after a partial release must not fail on an existing release. Create it if
# absent; otherwise refresh the attached assets in place.
if gh release view "v${VERSION}" >/dev/null 2>&1; then
	echo "Release v${VERSION} already exists — refreshing assets."
	gh release upload "v${VERSION}" "$BROKER_JAR" "$STUB_RUNNER_JAR" "$CHECKSUMS" --clobber
else
	gh release create "v${VERSION}" \
		--title "v${VERSION}" \
		--notes-file "$NOTES_FILE" \
		--generate-notes \
		"$BROKER_JAR" \
		"$STUB_RUNNER_JAR" \
		"$CHECKSUMS"
fi
