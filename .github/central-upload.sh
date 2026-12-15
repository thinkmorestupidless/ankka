#!/usr/bin/env bash
# Uploads a staged, signed release to Maven Central through the Central Portal, published by the portal
# itself once it validates. Asks repo1 first: the portal refuses a version it already holds.
#
#   SONATYPE_USERNAME=... SONATYPE_PASSWORD=... .github/central-upload.sh <staged directory> <name> <artifact> <version>
#
# A 201 says the bundle arrived, not that it will be published: v0.20.1 was accepted and never appeared.
# So the deployment's own state is asked for, and FAILED fails the job with the portal's reasons. One
# still in progress after ten minutes is a warning, since the sync can take an hour.
set -euo pipefail
staged="$1"; name="$2"; artifact="$3"; version="$4"
pom="https://repo1.maven.org/maven2/cloud/ankka/$artifact/$version/$artifact-$version.pom"
if [ "$(curl -s -o /dev/null -w '%{http_code}' "$pom" || true)" = "200" ]; then
  echo "::notice::$name $version is already on Maven Central; not uploading it again"; exit 0
fi
work="$(mktemp -d)"; trap 'rm -rf "$work"' EXIT
(cd "$staged" && zip -qr "$work/bundle.zip" cloud -x '*maven-metadata*')
token=$(printf '%s:%s' "$SONATYPE_USERNAME" "$SONATYPE_PASSWORD" | base64 | tr -d '\n')
api=https://central.sonatype.com/api/v1/publisher
code=$(curl -sS -o "$work/id" -w '%{http_code}' -H "Authorization: Bearer $token" \
  -F "bundle=@$work/bundle.zip" "$api/upload?publishingType=AUTOMATIC&name=$name-$version" || true)
echo "portal answered $code: $(cat "$work/id")"
[ "$code" = "201" ] || exit 1
for _ in $(seq 40); do
  curl -sS -H "Authorization: Bearer $token" -X POST "$api/status?id=$(cat "$work/id")" > "$work/status" || true
  state=$(jq -r '.deploymentState // empty' "$work/status" || true)
  case "$state" in
    PUBLISHED) echo "::notice::$name $version is published on Maven Central"; exit 0 ;;
    FAILED) echo "::error::Maven Central refused $name $version"; cat "$work/status"; exit 1 ;;
  esac
  sleep 15
done
echo "::warning::$name $version is still ${state:-unknown} on the Central Portal; look at its deployments page"
