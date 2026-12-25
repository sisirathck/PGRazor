package dev.pgrazor;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

/** User-selected, bounded backups. Never enumerates account or game storage. */
final class SettingsBackup {
    private static final int EXPORT=71, IMPORT=72, LIMIT=512*1024+SettingsBackupRules.ROUTE_CHARS;
    private static final int UNIVERSAL_LIMIT=4*1024*1024+SettingsBackupRules.ROUTE_CHARS*4;
    private static final String[] SCOPES={"pgrazor-map","pgrazor-overlays","pgrazor-saved-places-v1","pgrazor-livefeed","gym-itinerary-v1"};
    private static final String[][] KEYS={{"Stops","Gyms","Raids"},{"cooldown.fx","cooldown.fy","vgp.fx","vgp.fy","transfer.fx","transfer.fy","gym-feed.fx","gym-feed.fy","local-time.fx","local-time.fy","nearby.fx","nearby.fy","automation.fx","automation.fy","buddy-emotion.fx","buddy-emotion.fy","catch-chance.fx","catch-chance.fy","encounters.fx","encounters.fy","game-routes.fx","game-routes.fy","shiny.fx","shiny.fy","shundo.fx","shundo.fy"},{"places"},{"category","radius","minIv","myShinies","filters_v1","filter_presets_v1","nearbyShow","nearbyMinIv","nearbyOverlay","nearbyOverlayAlpha","nearbyOverlayTap","nearbyOverlayW2","nearbyOverlayH2"},{"entries"}};
    private final Activity activity;
    private final boolean universal;
    private TextView status;
    private Button export,restore,back;
    private boolean busy;
    private android.app.AlertDialog dialog;
    SettingsBackup(Activity activity){this(activity,false);}
    SettingsBackup(Activity activity,boolean universal){this.activity=activity;this.universal=universal;}
    void show(){
        LinearLayout root=new LinearLayout(activity);root.setOrientation(LinearLayout.VERTICAL);
        int p=Theme.dp(activity,20);root.setPadding(p,p*3,p,p*2);
        TextView title=new TextView(activity);title.setText(universal?"Universal Backup":"Settings backup");title.setTextSize(22);root.addView(title);
        TextView detail=new TextView(activity);detail.setText(universal
            ?"Export or restore a versioned Universal Backup (JSON v2) containing ALL user data: core & Automation Manager settings, Auto-tag rules, Smart Item Transfer rules, boost schedules, Automation Manager presets, favorites, saved GPX routes, gym itinerary, overlay/feed prefs, Spin Manager limits, AM layout, Multi-Account selection, and non-secret account profile metadata.\n\nLogin tokens, passwords, vaults, current coordinates, cooldown history, and active sessions are strictly excluded. Importing also accepts legacy v1 settings backups. Autopilot stays off after import."
            :"Save a backup outside the app to keep settings through reinstalls. Includes Favorites, saved GPX routes and gym list coordinates. Login tokens, current location, cooldown history and active routes are excluded.\n\nImport replaces the included settings and Favorites. It adds the saved GPX routes and replaces those with the same name. Your other saved routes stay. Autopilot stays off.");detail.setPadding(0,p,0,p);root.addView(detail);
        export=new Button(activity);export.setText(universal?"Export universal backup":"Export settings");root.addView(export);
        restore=new Button(activity);restore.setText(universal?"Import universal backup":"Import settings");root.addView(restore);
        status=new TextView(activity);status.setPadding(0,p,0,p);root.addView(status);
        back=new Button(activity);back.setText("Back to game");back.setOnClickListener(v->{if(dialog!=null)dialog.dismiss();else activity.finish();});root.addView(back);
        export.setOnClickListener(v->pick(EXPORT));restore.setOnClickListener(v->pick(IMPORT));
        ScrollView scroll=new ScrollView(activity);scroll.addView(root);Theme.style(scroll);
        // The standalone activity can have a light window behind the dark PGRazor theme.
        scroll.setBackgroundColor(Theme.surface());
        if(PgAssets.rooted()){
            detail.append("\n\nRoot uses a fixed file in the game's external files folder. Copy it elsewhere before uninstalling the game; to import, place your backup at this path:\n"+rootedFile());
            dialog=Theme.builder(Theme.wrap(activity)).setView(scroll).create();
            dialog.setCancelable(false);dialog.setOnShowListener(d->Theme.chrome(dialog));dialog.show();
        }else{
            // The page draws from the top of the window: drop the bare app-name bar and keep the content below the status bar.
            if(activity.getActionBar()!=null)activity.getActionBar().hide();
            scroll.setOnApplyWindowInsetsListener((v,in)->{v.setPadding(0,in.getSystemWindowInsetTop(),0,in.getSystemWindowInsetBottom());return in;});
            activity.setContentView(scroll);
        }
    }
    private File rootedFile(){File dir=activity.getExternalFilesDir(null);return dir==null?null:new File(dir,universal?"PGRazor-universal-backup.json":"PGRazor-settings.json");}
    private void pick(int code){
        if(PgAssets.rooted()){
            File file=rootedFile();
            if(file==null){status.setText("External storage is unavailable.");return;}
            Theme.show(Theme.builder(Theme.wrap(activity))
                .setMessage(code==EXPORT?"Replace the backup at "+file+"?":"Restore from the backup at "+file+"? Autopilot will stay off.")
                .setNegativeButton("Cancel",null).setPositiveButton("Continue",(d,w)->result(code,Activity.RESULT_OK,new Intent().setData(Uri.fromFile(file)))));
            return;
        }
        if(code==EXPORT){
            DocumentExport.choose(activity, EXPORT, universal?"PGRazor-universal-backup.json":"PGRazor-settings.json", "application/json", ()->run(EXPORT,null));
            return;
        }
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json");
        DocumentExport.startInDownloads(i);
        try{activity.startActivityForResult(i,code);}catch(android.content.ActivityNotFoundException | SecurityException e){status.setText("Cannot open the file picker.");}
    }
    void result(int request,int result,Intent data){
        if((request!=EXPORT&&request!=IMPORT)||result!=Activity.RESULT_OK||data==null||data.getData()==null)return;
        run(request,data.getData());
    }
    private void run(int request, Uri uri){
        if(busy)return;busy=true;
        export.setEnabled(false);restore.setEnabled(false);back.setEnabled(false);status.setText(request==EXPORT?"Saving backup...":"Restoring backup...");
        new Thread(()->{
            String message;
            try{
                if(request==EXPORT){
                    String prefix=universal?"PGRazor-universal-":"PGRazor-settings-";
                    String name=prefix+new java.text.SimpleDateFormat("yyyyMMdd-HHmmss",Locale.US).format(new Date())+".json";
                    VerifiedExport.Destination dest;
                    if(PgAssets.rooted()) dest=VerifiedExport.local(new File(uri.getPath()));
                    else if(uri==null) dest=DocumentExport.downloads(activity,name,"application/json");
                    else dest=DocumentExport.picked(activity,uri);
                    List<String> skipped=new ArrayList<>(),routes=new ArrayList<>(),unreadable=new ArrayList<>();
                    long bytes=VerifiedExport.save(dest, out->{
                        try {
                            JSONObject backup=universal?universalSnapshot(activity):snapshot(activity);
                            routes.addAll(SettingsBackupRules.putRoutes(backup,new GpxStore(activity).all(unreadable)));
                            writeBackup(backup,out,skipped,universal?UNIVERSAL_LIMIT:LIMIT);
                        }
                        catch(IOException e){throw e;}
                        catch(Exception e){throw new IOException("Could not prepare settings.",e);}
                    });
                    message=uri==null?"Saved to Downloads/PGRazor/"+name:(universal?"Universal backup exported and verified.":"Settings exported and verified.");
                    if(!skipped.isEmpty())message+="\nSkipped settings: "+String.join(", ",skipped);
                    if(!routes.isEmpty())message+="\nSkipped GPX routes: "+String.join(", ",routes);
                    if(!unreadable.isEmpty())message+="\nSkipped damaged GPX route files: "+unreadable.size();
                    Control.event(universal?"universal-backup":"settings-backup","verifiedBytes="+bytes+" skipped="+String.join(",",skipped)
                        +" skippedRoutes="+routes.size()+" damagedRoutes="+unreadable.size()); // Counts only: a route name can describe a place.
                }else{
                    JSONObject document;
                    int maxBytes=universal?UNIVERSAL_LIMIT:LIMIT;
                    try(InputStream in=activity.getContentResolver().openInputStream(uri)){
                        if(in==null)throw new IOException("Cannot open backup");
                        ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buf=new byte[8192];int n;
                        while((n=in.read(buf))!=-1){if(out.size()+n>maxBytes)throw new IOException("Backup is too large");out.write(buf,0,n);}
                        document=new JSONObject(new String(out.toByteArray(),StandardCharsets.UTF_8));
                    }
                    String summary=restore(activity,document);
                    message=summary+" Return to the game to use them. Autopilot is off.";
                }
            }catch(Exception e){
                Control.event("settings-backup","failed: "+e+" cause="+e.getCause());
                message=request==EXPORT && e instanceof IOException
                    ? DocumentExport.failure((IOException)e, uri!=null&&!PgAssets.rooted())
                    : "Backup failed: "+(e.getMessage()==null?"Invalid file or storage unavailable":e.getMessage());
            }
            final String text=message;activity.runOnUiThread(()->{busy=false;if(activity.isFinishing()||activity.isDestroyed())return;status.setText(text);export.setEnabled(true);restore.setEnabled(true);back.setEnabled(true);});
        },"pgrazor-settings-backup").start();
    }
    static void writeBackup(JSONObject backup,OutputStream out,List<String> skipped)throws IOException,JSONException {
        writeBackup(backup,out,skipped,LIMIT);
    }
    static void writeBackup(JSONObject backup,OutputStream out,List<String> skipped,int limit)throws IOException,JSONException {
        skipped.addAll(SettingsBackupRules.removeInvalid(backup));
        SettingsBackupRules.validate(backup);
        byte[] bytes=backup.toString(2).getBytes(StandardCharsets.UTF_8);
        if(bytes.length>limit)throw new IOException("Backup is too large.");
        out.write(bytes);
    }
    boolean isBusy(){return busy;}
    /** Universal Backup v2 snapshot: all settings + AM presets + layout + Spin Manager + Multi-Account + non-secret profile metadata. */
    private static synchronized JSONObject universalSnapshot(Context context)throws Exception{
        JSONObject result=new JSONObject();
        result.put("format",SettingsBackupRules.FORMAT_UNIVERSAL);
        result.put("version",SettingsBackupRules.VERSION_UNIVERSAL);
        result.put("exportedAt",System.currentTimeMillis());
        result.put("speedKmh",Control.engine.speedKmh);
        JSONObject settings=new JSONObject();
        Properties p=Control.exportSettings();
        for(String key:new TreeSet<>(p.stringPropertyNames())){
            if(SettingsBackupRules.isUniversalSettingKey(key))settings.put(key,p.getProperty(key));
        }
        result.put("settings",settings);
        JSONObject prefs=new JSONObject();
        for(int i=0;i<SCOPES.length;i++){
            Map<String,?> all=AccountProfiles.preferences(context,SCOPES[i]).getAll();
            JSONObject group=new JSONObject();
            for(String key:KEYS[i])if(all.containsKey(key))group.put(key,all.get(key));
            prefs.put(SCOPES[i],group);
        }
        result.put("preferences",prefs);

        // AM presets (current profile)
        String profileId=AccountProfiles.currentId();
        SharedPreferences presetStore=context.getSharedPreferences(ManagerPresets.prefsName(profileId),Context.MODE_PRIVATE);
        JSONObject amPresets=new JSONObject();
        amPresets.put("selected",presetStore.getString("selected",ManagerPresets.PRESET_ZERO_TOUCH));
        JSONObject presetMap=new JSONObject();
        for(String key:new TreeSet<>(presetStore.getAll().keySet())){
            if(!key.startsWith("plan/"))continue;
            String raw=presetStore.getString(key,"");
            if(raw.isEmpty())continue;
            try{presetMap.put(key.substring(5),new JSONObject(raw));}
            catch(JSONException ignored){}
        }
        amPresets.put("presets",presetMap);
        result.put(SettingsBackupRules.SECTION_AM_PRESETS,amPresets);

        // AM layout booleans
        SharedPreferences layoutStore=ManagerRules.layout(context);
        JSONObject layout=new JSONObject();
        for(Map.Entry<String,?> entry:layoutStore.getAll().entrySet()){
            if(entry.getValue() instanceof Boolean && entry.getKey().matches("[A-Za-z0-9._/-]{1,80}")){
                layout.put(entry.getKey(),entry.getValue());
            }
        }
        result.put(SettingsBackupRules.SECTION_AM_LAYOUT,layout);

        // Spin Manager limits/toggle only (no transient pauses/counters)
        JSONObject spin=new JSONObject();
        spin.put("enabled",SpinManager.enabled());
        spin.put("dailyLimit",SpinManager.dailyLimit());
        spin.put("weeklyLimit",SpinManager.weeklyLimit());
        result.put(SettingsBackupRules.SECTION_SPIN_MANAGER,spin);

        // AM Multi-Account config only (no running state/logs)
        result.put(SettingsBackupRules.SECTION_AM_MULTI_ACCOUNT,AutomationManagerMultiAccount.exportConfig());

        // Non-secret account profile metadata
        AccountProfileStore store=AccountProfiles.store();
        if(store!=null){
            JSONObject accounts=new JSONObject();
            accounts.put("globalSettings",store.globalSettings());
            accounts.put("globalLocation",store.globalLocation());
            accounts.put("mainId",store.mainId());
            JSONArray list=new JSONArray();
            for(AccountProfileStore.Profile prof:store.list()){
                JSONObject item=new JSONObject();
                item.put("id",prof.id);
                item.put("label",prof.label);
                if(prof.trainer!=null&&!prof.trainer.isEmpty())item.put("trainer",prof.trainer);
                if(prof.level>0)item.put("level",prof.level);
                item.put("lastUsed",prof.lastUsed);
                list.put(item);
            }
            accounts.put("profiles",list);
            result.put(SettingsBackupRules.SECTION_ACCOUNTS,accounts);
        }
        return result;
    }
    /** The current settings as they are, unchecked: an import also uses this to undo itself. */
    private static synchronized JSONObject snapshot(Context context)throws Exception{
        JSONObject result=new JSONObject();result.put("format","PGRazor settings");result.put("version",1);result.put("speedKmh",Control.engine.speedKmh);
        JSONObject settings=new JSONObject();Properties p=Control.exportSettings();
        for(String key:SettingsBackupRules.SETTINGS)if(p.containsKey(key))settings.put(key,p.getProperty(key));result.put("settings",settings);
        JSONObject prefs=new JSONObject();for(int i=0;i<SCOPES.length;i++){
            Map<String,?> all=AccountProfiles.preferences(context,SCOPES[i]).getAll();JSONObject group=new JSONObject();
            for(String key:KEYS[i])if(all.containsKey(key))group.put(key,all.get(key));prefs.put(SCOPES[i],group);
        }result.put("preferences",prefs);return result;
    }
    private static void writeGroup(Context c,String scope,JSONObject data,String[] keys)throws Exception{
        SharedPreferences.Editor edit=AccountProfiles.preferences(c,scope).edit();for(String key:keys)edit.remove(key);
        for(String key:keys)if(data.has(key)){
            Object value=data.get(key);
            if(value instanceof Boolean)edit.putBoolean(key,(Boolean)value);
            else if(value instanceof Number){if(scope.equals("pgrazor-overlays"))edit.putFloat(key,((Number)value).floatValue());else edit.putInt(key,((Number)value).intValue());}
            else edit.putString(key,(String)value);
        }if(!edit.commit())throw new IOException("Could not save settings");
    }
    private static synchronized String restore(Context context,JSONObject document)throws Exception{
        SettingsBackupRules.validate(document);
        boolean isUniversal=SettingsBackupRules.isUniversal(document);
        JSONObject previous=snapshot(context),prefs=document.getJSONObject("preferences");
        Properties props=new Properties();JSONObject settings=document.getJSONObject("settings");
        for(Iterator<String> it=settings.keys();it.hasNext();){
            String key=it.next();
            if(isUniversal?SettingsBackupRules.isUniversalSettingKey(key):Arrays.asList(SettingsBackupRules.SETTINGS).contains(key)){
                props.setProperty(key,settings.getString(key));
            }
        }
        List<GpxRoute> routes=SettingsBackupRules.routes(document);GpxStore.Restore restored=null;
        try{
            if(!routes.isEmpty())restored=new GpxStore(context).restore(routes);
            for(int i=0;i<SCOPES.length;i++)if(prefs.has(SCOPES[i]))writeGroup(context,SCOPES[i],prefs.getJSONObject(SCOPES[i]),KEYS[i]);
            Control.importSettings((android.app.Application)context.getApplicationContext(),props,document.getDouble("speedKmh"));
            if(prefs.has("gym-itinerary-v1"))AccountProfiles.preferences(context,"gym-itinerary-v1").edit().remove("next").remove("due").remove("shown").apply();
        }catch(Exception error){
            JSONObject old=previous.getJSONObject("preferences");for(int i=0;i<SCOPES.length;i++)try{writeGroup(context,SCOPES[i],old.getJSONObject(SCOPES[i]),KEYS[i]);}catch(Exception rollback){error.addSuppressed(rollback);}
            if(restored!=null)try{restored.rollback();}catch(Exception rollback){error.addSuppressed(rollback);}
            throw error;
        }
        if(restored!=null)restored.commit(); // Last, so a failed restore still has the old routes.
        if(!isUniversal)return "Settings restored.";
        List<String> parts=new ArrayList<>();
        parts.add("Settings & routes");
        if(document.has(SettingsBackupRules.SECTION_AM_PRESETS)){
            JSONObject amPresets=document.getJSONObject(SettingsBackupRules.SECTION_AM_PRESETS);
            SharedPreferences store=context.getSharedPreferences(ManagerPresets.prefsName(AccountProfiles.currentId()),Context.MODE_PRIVATE);
            SharedPreferences.Editor ed=store.edit();
            for(String key:new ArrayList<>(store.getAll().keySet()))if(key.startsWith("plan/"))ed.remove(key);
            if(amPresets.has("selected"))ed.putString("selected",amPresets.getString("selected"));
            int count=0;
            JSONObject map=amPresets.optJSONObject("presets");
            if(map!=null){
                for(Iterator<String> it=map.keys();it.hasNext();){
                    String name=it.next();
                    Object val=map.get(name);
                    ed.putString("plan/"+name,val instanceof JSONObject?val.toString():String.valueOf(val));
                    count++;
                }
            }
            ed.commit();
            parts.add(count+" preset(s)");
        }
        if(document.has(SettingsBackupRules.SECTION_AM_LAYOUT)){
            JSONObject layout=document.getJSONObject(SettingsBackupRules.SECTION_AM_LAYOUT);
            SharedPreferences.Editor ed=ManagerRules.layout(context).edit();
            for(Iterator<String> it=layout.keys();it.hasNext();){
                String key=it.next();
                ed.putBoolean(key,layout.getBoolean(key));
            }
            ed.commit();
        }
        if(document.has(SettingsBackupRules.SECTION_SPIN_MANAGER)){
            JSONObject sm=document.getJSONObject(SettingsBackupRules.SECTION_SPIN_MANAGER);
            if(sm.has("enabled"))SpinManager.setEnabled(sm.getBoolean("enabled"));
            if(sm.has("dailyLimit"))SpinManager.setDailyLimit(Math.max(SpinManager.MIN_LIMIT,sm.getInt("dailyLimit")));
            if(sm.has("weeklyLimit"))SpinManager.setWeeklyLimit(Math.max(SpinManager.MIN_LIMIT,sm.getInt("weeklyLimit")));
            parts.add("Spin limits");
        }
        if(document.has(SettingsBackupRules.SECTION_AM_MULTI_ACCOUNT)){
            AutomationManagerMultiAccount.importConfig(document.getJSONObject(SettingsBackupRules.SECTION_AM_MULTI_ACCOUNT));
            parts.add("Multi-Account");
        }
        if(document.has(SettingsBackupRules.SECTION_ACCOUNTS)){
            AccountProfileStore store=AccountProfiles.store();
            if(store!=null){
                JSONObject accounts=document.getJSONObject(SettingsBackupRules.SECTION_ACCOUNTS);
                List<AccountProfileStore.Profile> entries=new ArrayList<>();
                JSONArray arr=accounts.optJSONArray("profiles");
                if(arr!=null){
                    for(int i=0;i<arr.length();i++){
                        JSONObject p=arr.getJSONObject(i);
                        entries.add(AccountProfileStore.metadataProfile(
                            p.getString("id"),p.getString("label"),
                            p.optString("trainer",""),p.optInt("level",0),p.optLong("lastUsed",0L)));
                    }
                }
                int n=store.importMetadata(entries,
                    accounts.optBoolean("globalSettings",store.globalSettings()),
                    accounts.optBoolean("globalLocation",store.globalLocation()),
                    accounts.optString("mainId",store.mainId()));
                parts.add(n+" profile(s)");
            }
        }
        return "Universal backup restored ("+String.join(", ",parts)+"). Sign in to any newly restored account profiles once.";
    }
}
