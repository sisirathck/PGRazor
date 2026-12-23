import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


class SniperActivityStatsTest(unittest.TestCase):
    def test_session_reset(self):
        if not shutil.which('javac') or not shutil.which('java'):
            self.skipTest('JDK unavailable')
        with tempfile.TemporaryDirectory() as output:
            build = subprocess.run([
                'javac', '-encoding', 'UTF-8', '-d', output,
                str(ROOT / 'src/dev/pgrazor/SniperActivityStats.java'),
                str(ROOT / 'test/SniperActivityStatsTest.java')
            ], capture_output=True, text=True, timeout=30)
            self.assertEqual(build.returncode, 0, build.stdout + build.stderr)
            run = subprocess.run(['java', '-cp', output, 'dev.pgrazor.SniperActivityStatsTest'],
                                 capture_output=True, text=True, timeout=30)
            self.assertEqual(run.returncode, 0, run.stdout + run.stderr)

    def test_account_store(self):
        if not shutil.which('javac') or not shutil.which('java'):
            self.skipTest('JDK unavailable')
        with tempfile.TemporaryDirectory() as output:
            root = Path(output)
            stubs = {
                'android/content/Context.java': 'package android.content; public class Context {}',
                'android/content/SharedPreferences.java': """
                    package android.content;
                    import java.util.*;
                    public class SharedPreferences {
                        private final Map<String,Long> values = new HashMap<>();
                        public long getLong(String key,long fallback){return values.getOrDefault(key,fallback);}
                        public SharedPreferences edit(){return this;}
                        public SharedPreferences putLong(String key,long value){values.put(key,value);return this;}
                        public void apply(){}
                    }
                """,
                'dev/pgrazor/AccountProfiles.java': """
                    package dev.pgrazor;
                    import android.content.*;
                    import java.util.*;
                    public class AccountProfiles {
                        static String id;
                        static final Map<String,SharedPreferences> stores = new HashMap<>();
                        static SharedPreferences preferences(Context context,String scope){
                            String key=id+scope;
                            if(!stores.containsKey(key)) stores.put(key,new SharedPreferences());
                            return stores.get(key);
                        }
                    }
                """
            }
            paths = []
            for name, content in stubs.items():
                path = root / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(content, encoding='utf-8')
                paths.append(str(path))
            paths += [str(ROOT / 'src/dev/pgrazor/SniperActivityStore.java'),
                      str(ROOT / 'test/SniperActivityStoreTest.java')]
            build = subprocess.run(['javac', '-encoding', 'UTF-8', '-d', output, *paths],
                                   capture_output=True, text=True, timeout=30)
            self.assertEqual(build.returncode, 0, build.stdout + build.stderr)
            run = subprocess.run(['java', '-cp', output, 'dev.pgrazor.SniperActivityStoreTest'],
                                 capture_output=True, text=True, timeout=30)
            self.assertEqual(run.returncode, 0, run.stdout + run.stderr)
