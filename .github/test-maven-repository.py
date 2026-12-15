#!/usr/bin/env python3
"""What maven-repository.py and maven-publish.sh promise, on a bare repository and a local server."""

import functools
import http.server
import importlib.util
import os
import pathlib
import subprocess
import tempfile
import threading
import unittest

HERE = pathlib.Path(__file__).resolve().parent
spec = importlib.util.spec_from_file_location("maven_repository", HERE / "maven-repository.py")
repository = importlib.util.module_from_spec(spec)
spec.loader.exec_module(repository)
repository.ATTEMPTS, repository.PAUSE = 2, 0


class Quiet(http.server.SimpleHTTPRequestHandler):
    def log_message(self, *_):
        pass


def stage(root: pathlib.Path, artifact: str, version: str, body: str = "one") -> pathlib.Path:
    directory = root / "cloud" / "ankka" / artifact / version
    directory.mkdir(parents=True)
    for suffix in (".pom", ".jar"):
        (directory / f"{artifact}-{version}{suffix}").write_text(body)
        (directory / f"{artifact}-{version}{suffix}.asc").write_text("signature")
        (directory / f"{artifact}-{version}{suffix}.sha1").write_text("sum")
    return directory


class MavenRepository(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = pathlib.Path(temporary.name)
        self.staged, self.site = self.root / "staged", self.root / "site"
        self.staged.mkdir()
        self.site.mkdir()

    def serve(self) -> str:
        handler = functools.partial(Quiet, directory=str(self.site))
        server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), handler)
        threading.Thread(target=server.serve_forever, daemon=True).start()
        self.addCleanup(server.server_close)
        self.addCleanup(server.shutdown)
        return f"http://127.0.0.1:{server.server_port}"

    def refused(self, message: str, call, *arguments):
        with self.assertRaises(SystemExit) as stopped:
            call(*arguments)
        self.assertIn(message, str(stopped.exception.code))

    def test_versions_are_listed_in_order_of_number(self):
        for version in ("0.9.0", "0.21.0", "0.10.0"):
            stage(self.staged, "ankka-core_3", version)
        repository.add(self.staged, self.site)
        text = (self.site / "cloud/ankka/ankka-core_3/maven-metadata.xml").read_text()
        self.assertLess(text.index("<version>0.9.0<"), text.index("<version>0.10.0<"))
        self.assertIn("<release>0.21.0</release>", text)
        self.assertIn("<groupId>cloud.ankka</groupId>", text)

    def test_a_published_version_is_never_changed(self):
        jar = "cloud/ankka/ankka-core_3/1.0.0/ankka-core_3-1.0.0.jar"
        stage(self.staged, "ankka-core_3", "1.0.0")
        repository.add(self.staged, self.site)
        (self.staged / jar).write_text("two")
        repository.add(self.staged, self.site)
        self.assertEqual((self.site / jar).read_text(), "one")

    def test_nothing_unsigned_no_snapshot_and_nothing_at_all_is_refused(self):
        self.refused("holds no release", repository.add, self.staged, self.site)
        directory = stage(self.staged, "ankka-core_3", "1.0.0")
        (directory / "ankka-core_3-1.0.0.jar.asc").unlink()
        self.refused("is not signed", repository.add, self.staged, self.site)
        stage(self.root / "other", "ankka-core_3", "1.0.0-SNAPSHOT")
        self.refused("is not a release", repository.add, self.root / "other", self.site)
        self.assertEqual(list(self.site.iterdir()), [])

    def test_waiting_fails_for_a_file_that_is_missing_or_another_release_s(self):
        stage(self.staged, "ankka-core_3", "1.0.0")
        url = self.serve()
        self.refused("does not serve", repository.wait, self.staged, url)
        repository.add(self.staged, self.site)
        repository.wait(self.staged, url)
        pom = self.site / "cloud/ankka/ankka-core_3/1.0.0/ankka-core_3-1.0.0.pom"
        pom.write_text("another")
        self.refused("does not serve", repository.wait, self.staged, url)

    def test_the_publisher_pushes_once_and_a_second_run_adds_nothing(self):
        def git(*arguments, cwd=self.root):
            return subprocess.run(["git", *arguments], cwd=cwd, check=True, capture_output=True, text=True).stdout

        remote, seed = self.root / "remote.git", self.root / "seed"
        git("init", "-q", "--bare", "-b", "main", str(remote))
        git("init", "-q", "-b", "main", str(seed))
        git("-c", "user.name=t", "-c", "user.email=t@example.com", "commit", "-q", "--allow-empty", "-m", "seed", cwd=seed)
        git("push", "-q", str(remote), "main", cwd=seed)
        hook = remote / "hooks" / "post-receive"
        hook.write_text(f"#!/bin/sh\nGIT_WORK_TREE={self.site} git checkout -q -f main\n")
        hook.chmod(0o755)
        stage(self.staged, "ankka-core_3", "1.0.0")
        environment = {**os.environ, "MAVEN_REPO_URL": str(remote), "MAVEN_SITE": self.serve()}
        for _ in range(2):
            subprocess.run([str(HERE / "maven-publish.sh"), str(self.staged), "ankka 1.0.0"], env=environment, check=True, capture_output=True)
        self.assertEqual(git("rev-list", "--count", "main", cwd=remote).strip(), "2")


if __name__ == "__main__":
    unittest.main()
