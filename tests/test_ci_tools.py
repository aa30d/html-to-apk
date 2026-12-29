"""Regression tests for CI setup/diagnostics; no network, Android SDK, or secrets needed."""
import os
import pathlib
import subprocess
import tempfile
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]


class CiToolsTest(unittest.TestCase):
    def test_wrapper_preserves_exit_status_and_annotates_root_failure(self):
        result = subprocess.run(
            ["bash", str(ROOT / "scripts/ci-run.sh"), "bash", "-c",
             "printf 'actual test FAILED\\njava.lang.AssertionError: expected value\\n'; exit 7"],
            text=True, capture_output=True,
        )
        self.assertEqual(result.returncode, 7)
        annotation = result.stdout.split("::error title=")[-1]
        self.assertIn("java.lang.AssertionError: expected value", annotation)
        self.assertIn("%0A", annotation)

    def test_sdk_manager_is_discovered_without_being_on_path(self):
        with tempfile.TemporaryDirectory(prefix="folio sdk ") as directory:
            temp = pathlib.Path(directory)
            sdk = temp / "sdk"
            manager = sdk / "cmdline-tools/latest/bin/sdkmanager"
            manager.parent.mkdir(parents=True)
            manager.write_text('#!/bin/sh\nprintf "%s\\n" "$*"\n')
            manager.chmod(0o755)
            env = {**os.environ, "ANDROID_HOME": str(sdk),
                   "GITHUB_ENV": str(temp / "env"), "GITHUB_PATH": str(temp / "path")}
            result = subprocess.run(
                ["bash", str(ROOT / "scripts/install-android-sdk.sh")],
                env=env, text=True, capture_output=True,
            )
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertIn("platforms;android-35", result.stdout)
            self.assertIn(f"ANDROID_HOME={sdk}", (temp / "env").read_text())
            self.assertIn(str(sdk / "emulator"), (temp / "path").read_text())

    def test_report_exposes_junit_failure_not_gradle_lifecycle_stack(self):
        with tempfile.TemporaryDirectory() as directory:
            report = pathlib.Path(directory) / "android/app/build/outputs/androidTest-results/test.xml"
            report.parent.mkdir(parents=True)
            report.write_text('<testsuite><testcase classname="ExportTest" name="signs">'
                              '<failure message="expected signed APK">root cause\nstack frame</failure>'
                              '</testcase></testsuite>')
            result = subprocess.run(
                ["python3", str(ROOT / "scripts/ci-test-report.py")],
                cwd=directory, text=True, capture_output=True, check=True,
            )
            self.assertIn("::error title=ExportTest.signs::", result.stdout)
            self.assertIn("root cause%0Astack frame", result.stdout)


if __name__ == "__main__":
    unittest.main()
