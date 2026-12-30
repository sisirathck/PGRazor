"""Session stats rolling history: hourly and 24-hour changes, storage and resets."""
from pathlib import Path
import subprocess
import tempfile
import unittest
from test_control_java import java_tools

ROOT = Path(__file__).resolve().parents[1]

class SessionStatsHistoryJavaTests(unittest.TestCase):
    def test_rolling_changes(self):
        self.run_fixture('SessionStatsHistory', 'SessionStatsHistoryTest')

    def test_amoled_tap_scoped_baseline(self):
        self.run_fixture('AmAmoledSession', 'AmAmoledSessionTest')

    def run_fixture(self, source, test):
        compiler, runtime = java_tools()
        with tempfile.TemporaryDirectory(prefix='pgrazor-session-stats-') as work:
            sources = [ROOT / f'src/dev/pgrazor/{source}.java', ROOT / f'test/{test}.java']
            if source == 'AmAmoledSession':
                stubs = Path(work) / 'AccountStatsStubs.java'
                stubs.write_text('''package dev.pgrazor;
final class AccountProfiles { static String currentId() { return null; } }
final class AccountSwitcher { static String trainer(String id) { return ""; } }
final class AmProfileStatsStore {
    static void recordDelta(String id, String label, long xp, long dust, long caught,
                            long stops, double km, long elapsedMs) {}
}
''', encoding='utf-8')
                sources.append(stubs)
            result = subprocess.run([str(compiler), '-encoding', 'UTF-8', '-d', work, *map(str, sources)], capture_output=True, text=True, timeout=30)
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
            result = subprocess.run([str(runtime), '-cp', work, f'dev.pgrazor.{test}'], capture_output=True, text=True, timeout=30)
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
