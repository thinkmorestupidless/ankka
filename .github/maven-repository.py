#!/usr/bin/env python3
"""ankka's Maven repository, https://maven.ankka.cloud: the files of the repository ankka-cloud/maven.

    maven-repository.py add <staged> <checkout>   put a staged release into a checkout of ankka-cloud/maven
    maven-repository.py wait <staged> <url>       until <url> serves every staged file, or fail

<staged> is a directory in the Maven layout, as `sbt -Dankka.release.local=<staged> publishSigned` and
Gradle's staging repository write it.

A published version is never changed: `add` leaves a version the checkout already holds as it is, so a
release run again publishes only what the first run did not. It refuses a snapshot, and a file with no
signature. `wait` asks for every file, and compares each POM with the one staged, because a release that
was accepted and never published looks the same as one that worked until somebody needs it.
"""

import hashlib
import pathlib
import re
import shutil
import sys
import time
import urllib.error
import urllib.request
from datetime import datetime, timezone

CHECKSUMS = (".md5", ".sha1", ".sha256", ".sha512")
VERSION = re.compile(r"^\d+\.\d+\.\d+$")
ATTEMPTS, PAUSE = 60, 15  # a Pages deployment takes a minute or two; this allows fifteen


def versions(root: pathlib.Path) -> list[pathlib.Path]:
    """Every `<group>/<artifact>/<version>` directory: the ones that hold a POM."""
    return sorted({pom.parent for pom in root.rglob("*.pom")})


def files(directory: pathlib.Path) -> list[pathlib.Path]:
    return sorted(f for f in directory.iterdir() if f.is_file())


def refuse(message: str) -> None:
    sys.exit(f"::error::{message}")


def check(directory: pathlib.Path) -> None:
    if not VERSION.match(directory.name):
        refuse(f"{directory} is not a release: its version is not <major>.<minor>.<patch>")
    for file in files(directory):
        if file.suffix == ".asc" or file.name.endswith(CHECKSUMS):
            continue
        if not file.with_name(file.name + ".asc").is_file():
            refuse(f"{file} is not signed")


def metadata(artifact: pathlib.Path, group: str) -> None:
    """maven-metadata.xml: the versions there are, which is how a build tool finds a newer one."""
    found = sorted(
        (d.name for d in artifact.iterdir() if d.is_dir() and VERSION.match(d.name)),
        key=lambda v: tuple(int(n) for n in v.split(".")),
    )
    listed = "".join(f"      <version>{v}</version>\n" for v in found)
    updated = datetime.now(timezone.utc).strftime("%Y%m%d%H%M%S")
    text = (
        '<?xml version="1.0" encoding="UTF-8"?>\n<metadata>\n'
        f"  <groupId>{group}</groupId>\n  <artifactId>{artifact.name}</artifactId>\n  <versioning>\n"
        f"    <latest>{found[-1]}</latest>\n    <release>{found[-1]}</release>\n"
        f"    <versions>\n{listed}    </versions>\n"
        f"    <lastUpdated>{updated}</lastUpdated>\n  </versioning>\n</metadata>\n"
    ).encode()
    (artifact / "maven-metadata.xml").write_bytes(text)
    for name in ("md5", "sha1"):
        (artifact / f"maven-metadata.xml.{name}").write_text(hashlib.new(name, text).hexdigest())


def add(staged: pathlib.Path, checkout: pathlib.Path) -> None:
    found = versions(staged)
    if not found:
        refuse(f"{staged} holds no release")
    for directory in found:
        check(directory)
    for directory in found:
        relative = directory.relative_to(staged)
        target = checkout / relative
        if target.exists():
            print(f"already published, left as it is: {relative}")
            continue
        shutil.copytree(directory, target)
        metadata(target.parent, ".".join(relative.parts[:-2]))
        print(f"added {relative}")


def served(url: str) -> bytes | None:
    try:
        with urllib.request.urlopen(url, timeout=30) as answer:
            return answer.read()
    except (urllib.error.URLError, TimeoutError):
        return None


def wait(staged: pathlib.Path, base: str) -> None:
    missing = [f for d in versions(staged) for f in files(d) if not f.name.endswith(CHECKSUMS)]
    if not missing:
        refuse(f"{staged} holds no release")
    total = len(missing)
    for attempt in range(ATTEMPTS):
        left = []
        for file in missing:
            path = file.relative_to(staged).as_posix()
            body = served(f"{base.rstrip('/')}/{path}")
            # A signature is made anew by each run, so a run that published nothing has another one.
            if body is None or (file.suffix == ".pom" and body != file.read_bytes()):
                left.append(file)
        missing = left
        if not missing:
            print(f"::notice::{base} serves all {total} files")
            return
        print(f"{len(missing)} of {total} files not served yet")
        if attempt < ATTEMPTS - 1:
            time.sleep(PAUSE)
    refuse(f"{base} does not serve {missing[0].relative_to(staged)} and {len(missing) - 1} more")


if __name__ == "__main__":
    if len(sys.argv) != 4 or sys.argv[1] not in ("add", "wait"):
        sys.exit(__doc__)
    if sys.argv[1] == "add":
        add(pathlib.Path(sys.argv[2]), pathlib.Path(sys.argv[3]))
    else:
        wait(pathlib.Path(sys.argv[2]), sys.argv[3])
