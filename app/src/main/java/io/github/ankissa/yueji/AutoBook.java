package io.github.ankissa.yueji;

import java.time.*;
import java.util.*;
import org.json.*;

/** One in-memory transaction. The caller atomically commits book and private matching state together. */
final class AutoBook {
    static final long DAY=86400000L, NEAR=120000L;
    final JSONObject book, local, memory;
    final JSONArray rows, groups;
    final Map<String,JSONObject> byId=new HashMap<>();

    AutoBook(String raw) throws JSONException {
        book=new JSONObject(raw.isEmpty()?"{\"version\":1,\"rows\":[],\"budgets\":{}}":raw);
        if(book.getInt("version")!=1) throw new JSONException("version");
        book.getJSONObject("budgets");
        rows=book.getJSONArray("rows");
        Set<String> reserved=new HashSet<>();
        for(int i=0;i<rows.length();i++) reserved.add(rows.getJSONObject(i).optString("uid"));
        for(int i=0;i<rows.length();i++) {
            JSONObject r=rows.getJSONObject(i);
            String uid=r.optString("uid");
            if(uid.isEmpty()) {
                uid="legacy-"+i;
                while(reserved.contains(uid)) uid+="-";
                r.put("uid",uid);
            }
            if(byId.containsKey(uid)) throw new JSONException("duplicate row");
            byId.put(uid,r);
        }
        local=book.has("_local")?book.getJSONObject("_local"):new JSONObject();
        groups=local.has("groups")?local.getJSONArray("groups"):new JSONArray();
        memory=local.has("memory")?local.getJSONObject("memory"):new JSONObject();
        book.put("_local",local.put("memory",memory).put("groups",groups));
    }
    static String newId() { return UUID.randomUUID().toString(); }
    static String namespace(String src) { return src.replace("Page","").replace("Wx",""); }
    static boolean conflict(String a,String b) { return !a.isEmpty() && !b.isEmpty() && !a.equals(b); }
    static boolean same(String a,String b) { return !a.isEmpty() && a.equals(b); }
    static String merchantKey(String name) { return name.replaceAll("[\\s·（）()\\-]","").toLowerCase(Locale.ROOT); }
    String category(String merchant) {
        return memory.optString(merchantKey(merchant),Payment.category(merchant));
    }
    private JSONObject find(String uid) throws JSONException {
        for(int i=0;i<groups.length();i++) {
            JSONObject g=groups.getJSONObject(i);
            if(g.getString("uid").equals(uid)) return g;
        }
        return null;
    }
    void prune(long now) throws JSONException {
        Set<String> referenced=new HashSet<>();
        for(int i=0;i<groups.length();i++) {
            JSONArray refs=groups.getJSONObject(i).optJSONArray("candidates");
            if(refs!=null) for(int j=0;j<refs.length();j++) referenced.add(refs.getString(j));
        }
        for(int i=groups.length()-1;i>=0;i--) {
            JSONObject g=groups.getJSONObject(i);
            if(!g.has("reason") && now-g.getLong("seen")>DAY && !referenced.contains(g.getString("uid"))) groups.remove(i);
        }
    }
    private static void fill(JSONObject g,String key,String value) throws JSONException {
        if(g.optString(key).isEmpty() && !value.isEmpty()) g.put(key,value);
    }
    private static void attach(JSONObject g,Payment p) throws JSONException {
        fill(g,"bank",p.bank);
        fill(g,"channel",p.channel);
        fill(g,"tail",p.tail);
        fill(g,"merchant",p.merchant);
        if(!p.merchant.isEmpty() && (p.source.startsWith("ali") || p.source.startsWith("wx")))
            g.put("merchant",p.merchant);
        if(!p.order.isEmpty()) g.getJSONObject("orders").put(namespace(p.source),p.order);
        g.getJSONObject("events").put(p.source,p.fingerprint);
    }
    private static JSONObject metadata(JSONObject g) throws JSONException {
        return new JSONObject().put("time",g.getLong("time")).put("bank",g.optString("bank"))
                .put("channel",g.optString("channel")).put("merchant",g.optString("merchant"))
                .put("sources",g.getJSONObject("events").names());
    }
    private void post(JSONObject g) throws JSONException {
        String uid=g.getString("uid"), name=g.optString("merchant");
        String date=Instant.ofEpochMilli(g.getLong("time")).atZone(ZoneId.systemDefault()).toLocalDate().toString();
        JSONObject row=new JSONObject().put("uid",uid).put("date",date).put("amount",g.getLong("amount"))
                .put("cat",category(name)).put("kind","out").put("note",name).put("auto",metadata(g));
        g.remove("reason");
        byId.put(uid,row);
        rows.put(row);
    }
    private void enrich(JSONObject g) throws JSONException {
        JSONObject row=byId.get(g.getString("uid"));
        if(row==null) return;
        row.put("auto",metadata(g));
        if(!g.optBoolean("edited") && !g.optString("merchant").isEmpty()) {
            String name=g.getString("merchant");
            row.put("note",name).put("cat",category(name));
        }
    }
    // A source may only occupy one slot. Matching a bank event never consumes a second wallet receipt.
    String accept(Payment p,long now) throws JSONException {
        prune(now);
        JSONArray candidates=new JSONArray();
        JSONObject match=null;
        String ns=namespace(p.source);
        for(int i=groups.length()-1;i>=0;i--) {
            JSONObject g=groups.getJSONObject(i);
            JSONObject events=g.getJSONObject("events");
            if(same(p.fingerprint,events.optString(p.source))) return "重复提醒";
            if(!g.getString("type").equals(p.type)) continue;
            String order=g.getJSONObject("orders").optString(ns);
            if(conflict(p.order,order)) continue;
            long dt=Math.abs(g.getLong("time")-p.time);
            boolean exact=same(p.order,order);
            if(exact && g.getLong("amount")!=p.amount) {
                candidates.put(g.getString("uid"));
                continue;
            }
            if(exact) {
                if(events.has(p.source)) return "重复提醒";
                match=g; candidates=new JSONArray().put(g.getString("uid")); break;
            }
            if(p.amount==0 || g.getLong("amount")!=p.amount || dt>DAY) continue;
            if(conflict(p.channel,g.optString("channel")) || conflict(p.bank,g.optString("bank"))
                    || conflict(p.tail,g.optString("tail"))) continue;
            String a=merchantKey(p.merchant), b=merchantKey(g.optString("merchant"));
            boolean merchant=same(a,b);
            boolean channel=same(p.channel,g.optString("channel"));
            boolean bank=same(p.bank,g.optString("bank"));
            boolean tail=same(p.tail,g.optString("tail"));
            boolean late=dt>NEAR;
            boolean sameSource=events.has(p.source);
            boolean strong=late ? merchant && (tail || channel && bank) :
                    merchant || tail || channel && (bank || g.optString("bank").isEmpty()!=p.bank.isEmpty()) ||
                    bank && (g.optString("channel").isEmpty()!=p.channel.isEmpty());
            if(late && (!strong || sameSource)) continue;
            if(conflict(a,b)) strong=false;
            if(sameSource && !merchant && !tail && !channel && !bank) continue;
            if(g.optBoolean("ignored") && !strong) continue;
            candidates.put(g.getString("uid"));
            if(!sameSource && strong && !g.has("candidates")) match=g;
        }
        if(candidates.length()==1 && match!=null) {
            attach(match,p);
            if(match.optBoolean("ignored")) return "已忽略关联提醒";
            if(match.has("reason") && p.reason.isEmpty()) post(match);
            else enrich(match);
            return "合并提醒";
        }
        String reason=p.reason;
        JSONObject g=new JSONObject().put("uid",newId()).put("time",p.time).put("seen",now)
                .put("amount",p.amount).put("type",p.type).put("events",new JSONObject()).put("orders",new JSONObject());
        if(candidates.length()>0) {
            reason="疑似重复，请核对";
            g.put("candidates",candidates);
        }
        attach(g,p);
        groups.put(g);
        if(reason.isEmpty()) { post(g); return "自动入账"; }
        g.put("reason",reason);
        return "待确认";
    }

    private static void ignore(JSONObject g) throws JSONException {
        g.remove("reason"); g.remove("candidates"); g.put("ignored",true);
    }
    // Device-private state is never taken from a portable backup or the WebView.
    void change(JSONObject cmd,long now) throws JSONException {
        String op=cmd.getString("op");
        String id=cmd.optString("id");
        JSONObject g=find(id);
        if(op.equals("clear")) {
            JSONArray keys=memory.names();
            if(keys!=null) for(int i=0;i<keys.length();i++) memory.remove(keys.getString(i));
        } else if(op.equals("forget")) {
            memory.remove(id);
        } else if(op.equals("ignore") || op.equals("merge")) {
            if(g==null || !g.has("reason")) throw new JSONException("pending");
            if(op.equals("merge")) {
                String target=cmd.getString("target");
                JSONObject dest=find(target);
                if(dest==null || !byId.containsKey(target) || !contains(g.getJSONArray("candidates"),target))
                    throw new JSONException("target");
                for(String key:new String[]{"bank","channel","merchant","tail"}) fill(dest,key,g.optString(key));
                for(String key:new String[]{"events","orders"}) {
                    JSONObject from=g.getJSONObject(key);
                    for(Iterator<String> it=from.keys();it.hasNext();) {
                        String k=it.next();
                        fill(dest.getJSONObject(key),k,from.getString(k));
                    }
                }
                enrich(dest);
            }
            ignore(g);
        } else if(op.equals("restore")) {
            JSONObject next=cmd.getJSONObject("data");
            book.put("rows",next.getJSONArray("rows")).put("budgets",next.getJSONObject("budgets"));
            for(int i=0;i<groups.length();i++) ignore(groups.getJSONObject(i));
        } else if(op.equals("budget")) {
            book.put("budgets",cmd.getJSONObject("budgets"));
        } else if(op.equals("delete")) {
            rows.remove(index(id));
            if(g!=null) ignore(g);
        } else if(op.equals("save")) {
            JSONObject r=cmd.getJSONObject("row");
            String previous="";
            if(cmd.optBoolean("pending")) {
                if(g==null || !g.has("reason")) throw new JSONException("pending");
                g.remove("reason"); g.remove("candidates");
                g.put("edited",true);
                previous=category(g.optString("merchant"));
                rows.put(r.put("uid",id).put("auto",metadata(g)));
            } else if(!id.isEmpty()) {
                int i=index(id);
                JSONObject old=rows.getJSONObject(i);
                previous=old.getString("cat");
                if(old.has("auto")) r.put("auto",old.getJSONObject("auto"));
                if(g!=null) g.put("edited",true);
                rows.put(i,r.put("uid",id));
            } else rows.put(r.put("uid",newId()));
            if(r.has("auto") && "out".equals(r.getString("kind")) && !previous.equals(r.getString("cat"))) {
                String k=merchantKey(r.getJSONObject("auto").optString("merchant"));
                if(!k.isEmpty()) memory.put(k,r.getString("cat"));
            }
        } else throw new JSONException("operation");
        prune(now);
    }
    int index(String id) throws JSONException {
        for(int i=0;i<rows.length();i++) if(rows.getJSONObject(i).getString("uid").equals(id)) return i;
        throw new JSONException("row");
    }
    static boolean contains(JSONArray a,String id) throws JSONException {
        for(int i=0;i<a.length();i++) if(id.equals(a.getString(i))) return true;
        return false;
    }
    JSONObject snapshot(String revision) throws JSONException {
        JSONArray pending=new JSONArray();
        for(int i=groups.length()-1;i>=0;i--) {
            JSONObject g=groups.getJSONObject(i);
            if(!g.has("reason")) continue;
            boolean income=g.getString("type").equals("in");
            pending.put(metadata(g).put("uid",g.getString("uid")).put("reason",g.getString("reason"))
                    .put("amount",g.getLong("amount")).put("kind",income?"in":"out")
                    .put("cat",income?"其他":category(g.optString("merchant"))).put("candidates",g.optJSONArray("candidates")));
        }
        return new JSONObject().put("revision",revision).put("rows",rows).put("budgets",book.getJSONObject("budgets"))
                .put("version",1).put("pending",pending).put("memory",memory);
    }
}
