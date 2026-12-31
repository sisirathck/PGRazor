"""Dashboard diagnostics and independent counters using the real SessionStats dispatcher."""
from pathlib import Path
import subprocess
import tempfile
import unittest

from test_control_java import java_tools

ROOT = Path(__file__).resolve().parents[1]
STUBS = {
    'android/content/Context.java': '''package android.content;
public class Context {
    public static final int MODE_PRIVATE = 0;
    public Context getApplicationContext() { return this; }
    public SharedPreferences getSharedPreferences(String name, int mode) { return new SharedPreferences(); }
}
''',
    'android/content/SharedPreferences.java': '''package android.content;
import java.util.HashMap;
public class SharedPreferences {
    private final HashMap<String, String> data = new HashMap<>();
    public String getString(String key, String fallback) { return data.getOrDefault(key, fallback); }
    public Editor edit() { return new Editor(); }
    public class Editor {
        public Editor putString(String key, String value) { data.put(key, value); return this; }
        public void apply() {}
    }
}
''',
    'android/os/SystemClock.java': '''package android.os;
public class SystemClock {
    public static long elapsedRealtime() { return 8000L; }
    public static long elapsedRealtimeNanos() { return elapsedRealtime() * 1_000_000L; }
}
''',
    'org/json/JSONObject.java': '''package org.json;
import java.util.HashMap;
public class JSONObject {
    private final HashMap<String, String> items = new HashMap<>();
    public JSONObject(String text) {
        for (String field : text.substring(1, text.length()-1).split(",")) {
            String[] pair = field.split(":", 2);
            items.put(pair[0].replace("\\"", ""), pair[1]);
        }
    }
    public boolean has(String key) { return items.containsKey(key); }
    public double getDouble(String key) { return Double.parseDouble(items.get(key)); }
    public double optDouble(String key, double fallback) { return has(key) ? getDouble(key) : fallback; }
    public long optLong(String key, long fallback) { return has(key) ? Long.parseLong(items.get(key)) : fallback; }
}
''',
    'dev/pgrazor/AodStubs.java': '''package dev.pgrazor;
import android.content.SharedPreferences;
final class NativeCore {
    static long request;
    static void setAmoledStatsRequest(long value) { request = value; }
}
final class AccountProfiles {
    static String id = "first";
    static String currentId() { return id; }
    static boolean verified() { return true; }
}
final class AccountSwitcher {
    private static final SharedPreferences store = new SharedPreferences();
    static SharedPreferences runStore(String name) { return store; }
    static String trainer(String id) { return id; }
}
final class AmProfileStatsStore {
    static void recordDelta(String id, String label, long xp, long dust, long caught,
                            long stops, double km, long elapsedMs) {}
}
''',
}


class AmAodJavaTests(unittest.TestCase):
    def test_session_and_diagnostics(self):
        compiler, runtime = java_tools()
        with tempfile.TemporaryDirectory(prefix='pgrazor-aod-') as directory:
            work = Path(directory)
            sources = []
            for name, body in STUBS.items():
                path = work / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(body, encoding='utf-8')
                sources.append(path)
            for name in ('AmAmoledSession', 'AmAodHandoff', 'AmAodDiagnostics',
                         'AmManagerRunStats', 'SessionStats', 'SessionStatsHistory'):
                sources.append(ROOT / 'src/dev/pgrazor' / (name + '.java'))
            sources.append(ROOT / 'test/AmAodDiagnosticsTest.java')
            subprocess.run([compiler, '-encoding', 'UTF-8', '-d', work, *sources],
                           check=True, timeout=30)
            subprocess.run([runtime, '-cp', work, 'dev.pgrazor.AmAodDiagnosticsTest'],
                           check=True, timeout=30)
