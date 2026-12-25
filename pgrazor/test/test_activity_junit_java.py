"""Run the optional JUnit activity suite with a JUnit Platform standalone jar.

Set JUNIT_CONSOLE_JAR to junit-platform-console-standalone 1.12.2 (or a
compatible release). The rest of the project test suite has no JUnit dependency.
"""
import os
from pathlib import Path
import subprocess
import tempfile
import unittest
from test_control_java import java_tools

ROOT = Path(__file__).resolve().parents[1]
HERE = Path(__file__).resolve().parent


class ActivityJUnitTests(unittest.TestCase):
    def test_activities(self):
        jar = os.environ.get("JUNIT_CONSOLE_JAR")
        if not jar:
            self.skipTest("Set JUNIT_CONSOLE_JAR to run the JUnit activity suite")
        jar = Path(jar).resolve()
        self.assertTrue(jar.is_file(), f"JUnit console jar not found: {jar}")
        compiler, runtime = java_tools()
        sources = sorted((HERE / "auto_raid_stubs").rglob("*.java"))
        sources += [ROOT / "src/dev/pgrazor" / (name + ".java") for name in (
            "AutoRaid", "MultiAccount", "TrainerTeam", "RaidRunLog", "AutoRaidPreferences",
            "AutoMaxPreferences", "AutoGymPreferences", "MotionEngine")]
        sources.append(HERE / "ActivityPreferencesJUnitTest.java")
        with tempfile.TemporaryDirectory(prefix="pgrazor-junit-") as work:
            result = subprocess.run([str(compiler), "-encoding", "UTF-8", "-cp", str(jar),
                                     "-d", work, *map(str, sources)], capture_output=True, text=True, timeout=60)
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
            result = subprocess.run([str(runtime), "-jar", str(jar), "execute", "--class-path", work,
                                     "--select-class", "dev.pgrazor.ActivityPreferencesJUnitTest",
                                     "--fail-if-no-tests"], cwd=work, capture_output=True, text=True, timeout=60)
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
