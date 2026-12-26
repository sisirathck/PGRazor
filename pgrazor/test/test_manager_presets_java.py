"""Host unit tests for ManagerPresets Replace/Update and Delete fixes."""
import os
from pathlib import Path
import re
import subprocess
import tempfile
import unittest

from test_control_java import STUBS as CONTROL_STUBS, java_tools

ROOT = Path(__file__).resolve().parents[1]

STUBS = {
    "android/app/Activity.java": "package android.app; public class Activity extends android.content.Context { public void startActivity(android.content.Intent i){} }",
    "android/app/AlertDialog.java": "package android.app; public class AlertDialog { public static final int BUTTON_POSITIVE=-1; public interface OnClickListener { void onClick(Object d,int w); } public android.widget.Button getButton(int w){return new android.widget.Button();} public void show(){} public void dismiss(){} public static class Builder { public Builder(android.content.Context c){} public Builder setTitle(CharSequence s){return this;} public Builder setMessage(CharSequence s){return this;} public Builder setView(android.view.View v){return this;} public Builder setNegativeButton(CharSequence s,OnClickListener l){return this;} public Builder setPositiveButton(CharSequence s,OnClickListener l){return this;} public AlertDialog create(){return new AlertDialog();} } }",
    "android/content/ClipData.java": "package android.content; public class ClipData { public static ClipData newPlainText(CharSequence a,CharSequence b){return new ClipData();} }",
    "android/content/ClipboardManager.java": "package android.content; public class ClipboardManager { public void setPrimaryClip(ClipData c){} }",
    "android/content/Context.java": "package android.content; public class Context { public static final int MODE_PRIVATE=0; public static final String CLIPBOARD_SERVICE=\"clipboard\"; public SharedPreferences getSharedPreferences(String n,int m){return new SharedPreferences();} public Object getSystemService(String s){return null;} }",
    "android/content/Intent.java": "package android.content; public class Intent { public Intent(Context c,Class<?> cls){} public Intent putExtra(String k,boolean v){return this;} }",
    "android/content/SharedPreferences.java": """package android.content;
public class SharedPreferences {
 private final java.util.Map<String,Object> values=new java.util.HashMap<>();
 public java.util.Map<String,?> getAll(){return new java.util.HashMap<>(values);}
 public String getString(String k,String d){Object v=values.get(k);return v instanceof String?(String)v:d;}
 public Editor edit(){return new Editor();}
 public class Editor {
  private final java.util.Map<String,Object> writes=new java.util.HashMap<>();
  private final java.util.Set<String> removals=new java.util.HashSet<>();
  public Editor putString(String k,String v){writes.put(k,v);removals.remove(k);return this;}
  public Editor remove(String k){removals.add(k);writes.remove(k);return this;}
  public void apply(){for(String r:removals)values.remove(r);values.putAll(writes);}
  public boolean commit(){apply();return true;}
 }
}""",
    "android/text/InputFilter.java": "package android.text; public interface InputFilter { class LengthFilter implements InputFilter { public LengthFilter(int n){} } }",
    "android/text/InputType.java": "package android.text; public class InputType { public static final int TYPE_CLASS_TEXT=1, TYPE_CLASS_NUMBER=2, TYPE_TEXT_FLAG_MULTI_LINE=131072; }",
    "android/text/TextUtils.java": "package android.text; public class TextUtils { public static boolean equals(CharSequence a,CharSequence b){return java.util.Objects.equals(a,b);} }",
    "android/view/View.java": "package android.view; public class View { public interface OnClickListener { void onClick(View v); } public void setOnClickListener(OnClickListener l){} public android.content.Context getContext(){return new android.content.Context();} }",
    "android/widget/Button.java": "package android.widget; public class Button extends android.view.View { public CharSequence getText(){return \"\";} public void setText(CharSequence s){} public void setEnabled(boolean b){} }",
    "android/widget/EditText.java": "package android.widget; public class EditText extends android.view.View { public EditText(android.content.Context c){} public void setSingleLine(){} public void setHint(CharSequence h){} public void setText(CharSequence t){} public void setSelection(int n){} public void setFilters(android.text.InputFilter[] f){} public void setInputType(int t){} public void setMinLines(int n){} public void setMaxLines(int n){} public void setError(CharSequence e){} public CharSequence getText(){return \"\";} }",
    "android/widget/PopupMenu.java": "package android.widget; public class PopupMenu { public interface OnMenuItemClickListener { boolean onMenuItemClick(Item item); } public PopupMenu(android.content.Context c,android.view.View v){} public Menu getMenu(){return new Menu();} public void show(){} public static class Menu { public Item add(CharSequence s){return new Item();} } public static class Item { public Item setEnabled(boolean b){return this;} public Item setOnMenuItemClickListener(OnMenuItemClickListener l){return this;} } }",
    "android/widget/Toast.java": "package android.widget; public class Toast { public static final int LENGTH_SHORT=0; public static Toast makeText(android.content.Context c,CharSequence t,int d){return new Toast();} public void show(){} }",
    "dev/pgrazor/AccountProfileStore.java": "package dev.pgrazor; public final class AccountProfileStore { public static final String DEFAULT_ID=\"default\"; }",
    "dev/pgrazor/AccountProfiles.java": "package dev.pgrazor; final class AccountProfiles { static String currentId(){return \"default\";} static String amOwnerId(){return \"default\";} }",
    "dev/pgrazor/DialogLifecycle.java": "package dev.pgrazor; final class DialogLifecycle { static void bind(android.app.Activity a,android.app.AlertDialog d,Runnable r){} }",
    "dev/pgrazor/Theme.java": "package dev.pgrazor; final class Theme { static void chrome(android.app.AlertDialog d){} }",
    "dev/pgrazor/PgAssets.java": "package dev.pgrazor; final class PgAssets { static boolean rooted(){return false;} }",
    "dev/pgrazor/SettingsBackup.java": "package dev.pgrazor; final class SettingsBackup { SettingsBackup(android.app.Activity a,boolean u){} void show(){} }",
    "dev/pgrazor/LogActivity.java": "package dev.pgrazor; public final class LogActivity extends android.app.Activity {}",
    "dev/pgrazor/AutomationManager.java": """package dev.pgrazor;
import java.util.Properties;
public final class AutomationManager {
 static final AutomationManagerPreferences prefs = new AutomationManagerPreferences();
 private static java.util.List<AutomationManagerPlan.Step> plan = new java.util.ArrayList<>();
 static boolean active;
 static boolean active(){return active;}
 static void setAutoAreaCatchRadiusM(int m){prefs.setAutoAreaCatchRadiusM(m);}
 static int autoAreaCatchRadiusM(){return prefs.savedAutoAreaCatchRadiusM();}
 static boolean isDeferredRetryBlocked(boolean atEndOfSet, boolean skippedNoMove, long elapsedSinceDeferMs, long minWaitMs){return !atEndOfSet && (skippedNoMove || elapsedSinceDeferMs < minWaitMs);}
 static void read(Properties p){prefs.read(p);plan=AutomationManagerPlan.read(p);}
 static void write(Properties p){prefs.write(p);AutomationManagerPlan.write(p,plan);}
}""",
    "dev/pgrazor/Control.java": "package dev.pgrazor; final class Control { static void saveSettings(){} }",
    "dev/pgrazor/EzDailies.java": "package dev.pgrazor; final class EzDailies { enum Step { GIFTS; int bit(){return 2;} } }",
    "dev/pgrazor/MultiAccount.java": CONTROL_STUBS["dev/pgrazor/MultiAccount.java"],
    "dev/pgrazor/TrainerTeam.java": CONTROL_STUBS["dev/pgrazor/TrainerTeam.java"],
    "dev/pgrazor/AodBoosts.java": "package dev.pgrazor; final class AodBoosts { static final int DAILY_INCENSE=3; static final String[] NAMES={\"Lucky Egg\",\"Star Piece\",\"Incense\",\"Daily Adventure Incense\"}; }",
    "dev/pgrazor/AutoWalkPlanner.java": "package dev.pgrazor; final class AutoWalkPlanner { static final int MAX_STOPS=5000; }",
}


class ManagerPresetsJavaTests(unittest.TestCase):
    def test_replace_and_delete_when_edited(self):
        sdk = Path(os.environ.get('ANDROID_HOME', str(Path(os.environ.get('LOCALAPPDATA', str(Path.home()))) / 'Android/Sdk')))
        json_sources = sorted((sdk / 'sources').glob('android-*/org/json'), reverse=True)
        if not json_sources:
            self.skipTest('Android SDK JSON sources unavailable')
        compiler, runtime = java_tools()
        with tempfile.TemporaryDirectory(prefix='pgrazor-presets-test-') as directory:
            work = Path(directory)
            sources = []
            for relative, text in STUBS.items():
                p = work / relative
                p.parent.mkdir(parents=True, exist_ok=True)
                p.write_text(text, encoding='utf-8')
                sources.append(p)
            for original in json_sources[0].glob('*.java'):
                text = original.read_text(encoding='utf-8')
                text = re.sub(r'^import (?:static )?(?:android\.|libcore\.).*;\s*$', '', text, flags=re.M)
                text = re.sub(r'@(?:UnsupportedAppUsage|SystemApi|NonNull|Nullable)(?:\([^)]*\))?\s*', '', text)
                target = work / original.name
                target.write_text(text, encoding='utf-8')
                sources.append(target)
            sources.extend(ROOT / 'src/dev/pgrazor' / name for name in (
                'AutomationManagerPlan.java', 'AutomationManagerPreferences.java', 'ManagerPresets.java'))
            sources.append(ROOT / 'test/ManagerPresetsTest.java')
            classes = work / 'classes'
            compiled = subprocess.run([str(compiler), '-encoding', 'UTF-8', '-d', str(classes), *map(str, sources)],
                                      capture_output=True, text=True, timeout=30)
            self.assertEqual(compiled.returncode, 0, compiled.stdout + compiled.stderr)
            ran = subprocess.run([str(runtime), '-cp', str(classes), 'dev.pgrazor.ManagerPresetsTest'],
                                 capture_output=True, text=True, timeout=15)
            self.assertEqual(ran.returncode, 0, ran.stdout + ran.stderr)
            self.assertIn('PASS: ManagerPresets', ran.stdout)


if __name__ == '__main__':
    unittest.main()
