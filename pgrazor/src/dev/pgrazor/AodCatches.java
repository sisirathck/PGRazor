package dev.pgrazor;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Session history is independent of the short queue for the dashboard ticker. */
final class AodCatches {
    private final ArrayDeque<Notice> queue=new ArrayDeque<>();
    private static final int HISTORY_LIMIT = 400;
    private final ArrayList<Notice> history=new ArrayList<>();
    private final ArrayList<Notice> fled=new ArrayList<>();
    private final LinkedHashMap<String,Notice> encounters=new LinkedHashMap<>();
    // Suppress late breakaway callbacks even after an immediate transfer.
    private final java.util.LinkedHashSet<String> caughtEncounters=new java.util.LinkedHashSet<>();
    private final HashMap<String,Notice> byId=new HashMap<>();
    private final LinkedHashMap<String,String> early=new LinkedHashMap<>();
    private long next;
    private int revision,totalCaught;
    static final class Notice {
        final int dex,sum,atk,def,hp,cp;
        final boolean shiny;
        final String id;
        final long at;
        volatile String state;
        Notice(JSONObject o,long at)throws JSONException{
            dex=o.getInt("dex");cp=o.optInt("cp");
            JSONArray iv=o.getJSONArray("iv");
            if(dex<=0||iv.length()!=3)throw new JSONException("Invalid catch");
            atk=iv.getInt(0);def=iv.getInt(1);hp=iv.getInt(2);
            if(atk<0||atk>15||def<0||def>15||hp<0||hp>15)throw new JSONException("Invalid IV");
            sum=atk+def+hp;shiny=o.optBoolean("shiny");
            id=o.optString("caughtId","");this.at=at;
            state="not transferred";
        }
        Notice(String encounter,Notice known,int species,long now){
            id=encounter;at=now;state="fled";
            dex=known==null?species:known.dex;
            cp=known==null?0:known.cp;
            shiny=known!=null&&known.shiny;
            sum=known==null?-1:known.sum;
            atk=known==null?-1:known.atk;
            def=known==null?-1:known.def;
            hp=known==null?-1:known.hp;
        }
        String name(JSONObject names){
            if(dex<=0)return "Unknown Pokémon";
            String fallback="#"+dex;
            return (shiny?"★ ":"")+(names==null?fallback:names.optString(String.valueOf(dex),fallback));
        }
        String percent(){return sum==45?"100%":String.format(Locale.US,"%.1f%%",100.0*sum/45);}
        String label(JSONObject names){return "Caught "+name(names)+"  ·  "+percent()+" IV";}
        String status(){
            switch(state){
                case "transferred":return "Transferred";
                case "fled":return "Fled";
                case "kept":return "Kept";
                case "pending":return "Transfer pending";
                case "unconfirmed":return "Transfer unconfirmed";
                default:return "Not transferred";
            }
        }
    }
    // Some result callbacks have only an encounter ID. Never guess by species.
    synchronized void encounter(String detail,long now){
        try{
            JSONObject o=new JSONObject(detail);
            String eid=o.optString("eid","");
            if(eid.isEmpty()||"0".equals(eid))return;
            encounters.put(eid,new Notice(o,now));
            if(encounters.size()>256)encounters.remove(encounters.keySet().iterator().next());
        }catch(JSONException ignored){}
    }

    synchronized void caughtEncounter(String eid){
        if(eid==null||eid.isEmpty()||"0".equals(eid))return;
        encounters.remove(eid);
        caughtEncounters.add(eid);
        if(caughtEncounters.size()>HISTORY_LIMIT) caughtEncounters.remove(caughtEncounters.iterator().next());
        if(fled.removeIf(row->eid.equals(row.id)))revision++;
    }

    synchronized void addFled(String detail,long now){
        try{
            JSONObject o=new JSONObject(detail);
            String eid=o.optString("eid","");
            if("0".equals(eid))eid="";
            if(caughtEncounters.contains(eid))return;
            Notice known=encounters.remove(eid);
            if(o.has("iv"))known=new Notice(o,now);
            Notice item=new Notice(eid,known,o.optInt("dex"),now);
            if(!eid.isEmpty()){
                for(int i=fled.size()-1;i>=0;i--){
                    Notice old=fled.get(i);
                    if(!eid.equals(old.id))continue;
                    if((old.sum<0&&item.sum>=0)||(old.dex<=0&&item.dex>0)){
                        fled.set(i,item);revision++;
                    }
                    return;
                }
            }
            if(fled.size()>=HISTORY_LIMIT)fled.remove(0);
            fled.add(item);revision++;
        }catch(JSONException ignored){}
    }
    synchronized int size(){return totalCaught;}
    synchronized int revision(){return revision;}
    synchronized Notice[] recent(boolean shinyOnly, boolean showFled, int limit) {
        ArrayList<Notice> source=showFled?fled:history;
        ArrayList<Notice> result = new ArrayList<>();
        for (int i = source.size() - 1; i >= 0 && result.size() < limit; i--) {
            Notice item = source.get(i);
            if ("transferred".equals(item.state) || "pending".equals(item.state)) continue;
            if (!shinyOnly || item.shiny) result.add(item);
        }
        return result.toArray(new Notice[0]);
    }

    synchronized void transfer(String kind,String detail){
        try{
            JSONObject o=new JSONObject(detail);
            String id=o.optString("id","");
            if(id.isEmpty()||id.equals("0"))return;
            String state;
            switch(kind){
                case "transfer-confirmed":state="transferred";break;
                case "transfer-requested":state="pending";break;
                case "transfer-kept":state="kept";break;
                case "transfer-error":state="unconfirmed";break;
                case "aod-transfer":state=o.getString("state");break;
                default:return;
            }
            Notice entry=byId.get(id);
            String old=entry==null?early.get(id):entry.state;
            if(state.equals(old)||"transferred".equals(old)||("pending".equals(state)&&"unconfirmed".equals(old)))return;
            if(entry!=null){entry.state=state;revision++;}
            else{
                early.put(id,state);
                if(early.size()>128)early.remove(early.keySet().iterator().next());
            }
        }catch(JSONException ignored){}
    }
    private boolean append(Notice item){
        if(!item.id.isEmpty()&&!item.id.equals("0")){
            if(byId.containsKey(item.id))return false;
            byId.put(item.id,item);
            String state=early.remove(item.id);
            if(state!=null)item.state=state;
        }
        if (history.size() >= HISTORY_LIMIT) {
            Notice oldest = history.remove(0);
            byId.remove(oldest.id, oldest);
        }
        history.add(item);totalCaught++;revision++;return true;
    }
    synchronized void add(String detail,long now){
        if(detail==null)return;
        try{
            JSONObject o=new JSONObject(detail);
            caughtEncounter(o.optString("eid",""));
            Notice item=new Notice(o,now);
            if(!append(item))return;
            if(queue.size()==5)queue.removeFirst();
            queue.addLast(item);
        }catch(JSONException ignored){}
    }
    // Persist only display facts. Internal encounter IDs, coordinates and account IDs stay out of files.
    static final class Snapshot {
        final Notice[] kept, escaped;
        final int caught;
        Snapshot(AodCatches data){
            synchronized(data){
                kept=data.recent(false,false,HISTORY_LIMIT);
                escaped=data.recent(false,true,HISTORY_LIMIT);
                caught=data.size();
            }
        }
        private JSONArray encode(Notice[] rows)throws JSONException{
            JSONArray result=new JSONArray();
            for(int i=rows.length-1;i>=0;i--){
                Notice row=rows[i];
                if("transferred".equals(row.state)||"pending".equals(row.state))continue;
                JSONObject o=new JSONObject().put("dex",row.dex).put("cp",row.cp)
                    .put("shiny",row.shiny).put("state",row.state);
                if(row.sum>=0)o.put("iv",new JSONArray().put(row.atk).put(row.def).put(row.hp));
                result.put(o);
            }
            return result;
        }
        void write(JSONObject out)throws JSONException{
            out.put("catches",encode(kept)).put("fled",encode(escaped));
        }
    }

    static AodCatches restore(JSONObject source)throws JSONException{
        AodCatches data=new AodCatches();
        JSONArray kept=source.getJSONArray("catches"),escaped=source.getJSONArray("fled");
        if(kept.length()>HISTORY_LIMIT||escaped.length()>HISTORY_LIMIT)throw new JSONException("Invalid history");
        for(int i=0;i<kept.length();i++){
            JSONObject o=kept.getJSONObject(i);
            Notice row=new Notice(o,0);
            row.state=o.optString("state","not transferred");
            data.append(row);
        }
        for(int i=0;i<escaped.length();i++)data.addFled(escaped.getJSONObject(i).toString(),0);
        return data;
    }

    synchronized Notice current(long now){
        while(!queue.isEmpty()&&now-queue.peekFirst().at>9000)queue.removeFirst();
        if(next>0&&now>=next){
            if(!queue.isEmpty()&&queue.peekFirst()==displayed)queue.removeFirst();
            displayed=null;next=0;
        }
        if(next==0&&!queue.isEmpty()){
            displayed=queue.peekFirst();
            next=now+1900;
        }
        return displayed;
    }
    private Notice displayed;
    synchronized void reset(){
        queue.clear();history.clear();fled.clear();encounters.clear();caughtEncounters.clear();byId.clear();early.clear();totalCaught=0;revision++;next=0;displayed=null;
    }
}
