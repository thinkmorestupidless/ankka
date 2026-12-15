#!/usr/bin/env bash
# Publishes a staged, signed release to https://maven.ankka.cloud, and waits until it is served.
#
#   MAVEN_REPO_TOKEN=... .github/maven-publish.sh <staged directory> <what is being published>
#
# The repository is the files of ankka-cloud/maven, which GitHub Pages serves. Two jobs of one release
# publish here (the sbt modules, then the Kotlin SDK), and a push that another overtook is made again
# from the new tip.
set -euo pipefail
staged="$(cd "$1" && pwd)"; what="$2"
here="$(cd "$(dirname "$0")" && pwd)"
remote="${MAVEN_REPO_URL:-https://x-access-token:${MAVEN_REPO_TOKEN:-}@github.com/ankka-cloud/maven.git}"
site="${MAVEN_SITE:-https://maven.ankka.cloud}"
work="$(mktemp -d)"; trap 'rm -rf "$work"' EXIT

for attempt in 1 2 3 4 5; do
  rm -rf "$work/maven"
  git clone --quiet --depth 1 "$remote" "$work/maven"
  python3 "$here/maven-repository.py" add "$staged" "$work/maven"
  cd "$work/maven"
  git add -A
  if git diff --cached --quiet; then echo "nothing to add"; break; fi
  git -c user.name='github-actions[bot]' \
    -c user.email='41898282+github-actions[bot]@users.noreply.github.com' commit --quiet -m "$what"
  if git push --quiet origin HEAD:main; then break; fi
  [ "$attempt" -lt 5 ] || { echo "::error::ankka-cloud/maven took no push in five attempts"; exit 1; }
  cd "$here"; sleep $((attempt * 3))
done
cd "$here"
python3 "$here/maven-repository.py" wait "$staged" "$site"
