package io.github.ankissa.yueji;

import java.time.*;
import java.util.*;
import org.json.*;

/** One in-memory transaction. The caller atomically commits book and private matching state together. */
final class AutoBook {
    static final long DAY=86400000L, NEAR=120000L;
    final JSONObject book, local, memory, history;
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
        history=local.has("history")?local.getJSONObject("history"):new JSONObject();
        book.put("_local",local.put("memory",memory).put("groups",groups).put("history",history));
    }
    static String newId() { return UUID.randomUUID().toString(); }
    static String namespace(String src) { return src.replace("Page","").replace("Wx",""); }
    static boolean conflict(String a,String b) { return !a.isEmpty() && !b.isEmpty() && !a.equals(b); }
    static boolean same(String a,String b) { return !a.isEmpty() && a.equals(b); }
    static String merchantKey(String name) { return name.replaceAll("[\\s·（）()\\-]","").toLowerCase(Locale.ROOT); }
    String category(String merchant) {
        return memory.optString(merchantKey(merchant),Payment.category(merchant));
    }
    private static String memoryKey(JSONObject info,String kind) {
        String key=merchantKey(info.optString("merchant"));
        if(key.isEmpty()||!info.optBoolean("transfer"))return key;
        return ("in".equals(kind)?"收款 · ":"转出 · ")+key;
    }
    private String preferred(JSONObject info,String kind){
        if(info.optBoolean("transfer"))return memory.optString(memoryKey(info,kind),"其他");
        return "in".equals(kind)?"其他":category(info.optString("merchant"));
    }
    JSONObject find(String uid) throws JSONException {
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
            String uid=g.getString("uid");
            if(!g.has("reason") && now-g.getLong("seen")>DAY && !referenced.contains(uid)){
                if(!g.optBoolean("ignored")&&byId.containsKey(uid)) remember(g);
                groups.remove(i);
            }
        }
    }
    void remember(JSONObject g)throws JSONException{
        String id=g.getString("uid");
        JSONObject h=new JSONObject().put("orders",g.getJSONObject("orders"));
        if(g.optBoolean("dayOnly"))h.put("dayOnly",true);
        if(g.has("proofs"))h.put("proofs",g.getJSONObject("proofs"));
        if(h.length()>1||h.getJSONObject("orders").length()>0)history.put(id,h);
    }
    // Reconstruct linking metadata for legacy/manual entries without replacing user fields.
    JSONObject link(JSONObject row)throws JSONException{
        String id=row.getString("uid");
        JSONObject m=row.optJSONObject("auto"),h=history.optJSONObject(id);
        if(m==null)m=new JSONObject();
        if(h==null)h=new JSONObject();
        JSONObject events=new JSONObject();
        JSONArray src=m.optJSONArray("sources");
        if(src!=null)for(int i=0;i<src.length();i++)events.put(src.getString(i),"");
        long noon=LocalDate.parse(row.getString("date")).atTime(12,0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        return new JSONObject().put("uid",id).put("type",row.getString("kind")).put("amount",row.getLong("amount"))
            .put("time",m.optLong("time",noon)).put("seen",0L).put("edited",true)
            .put("dayOnly",!m.has("time")||m.optBoolean("dayOnly")||h.optBoolean("dayOnly")).put("events",events)
            .put("funding",m.optString("funding")).put("transfer",m.optBoolean("transfer"))
            .put("orders",h.has("orders")?h.getJSONObject("orders"):new JSONObject()).put("proofs",h.optJSONObject("proofs"))
            .put("merchant",m.optString("merchant")).put("channel",m.optString("channel")).put("bank",m.optString("bank"));
    }
    static void fill(JSONObject g,String key,String value) throws JSONException {
        if(g.optString(key).isEmpty() && !value.isEmpty()) g.put(key,value);
    }
    private static void attach(JSONObject g,Payment p) throws JSONException {
        fill(g,"funding",p.funding);
        if(p.transfer)g.put("transfer",true);
        fill(g,"bank",p.bank);
        fill(g,"channel",p.channel);
        fill(g,"tail",p.tail);
        fill(g,"merchant",p.merchant);
        if(!p.merchant.isEmpty() && (p.source.startsWith("ali") || p.source.startsWith("wx")))
            g.put("merchant",p.merchant);
        if(!p.order.isEmpty()) g.getJSONObject("orders").put(namespace(p.source),p.order);
        g.getJSONObject("events").put(p.source,p.fingerprint);
    }
    static JSONObject metadata(JSONObject g) throws JSONException {
        JSONObject m=new JSONObject().put("time",g.getLong("time")).put("bank",g.optString("bank"))
                .put("channel",g.optString("channel")).put("merchant",g.optString("merchant"))
                .put("sources",g.getJSONObject("events").names());
        if(g.optBoolean("dayOnly"))m.put("dayOnly",true);
        if(!g.optString("funding").isEmpty())m.put("funding",g.getString("funding"));
        if(g.optBoolean("transfer"))m.put("transfer",true);
        return m;
    }
    private void post(JSONObject g) throws JSONException {
        String uid=g.getString("uid"), name=g.optString("merchant");
        String date=Instant.ofEpochMilli(g.getLong("time")).atZone(ZoneId.systemDefault()).toLocalDate().toString();
        JSONObject row=new JSONObject().put("uid",uid).put("date",date).put("amount",g.getLong("amount"))
                .put("cat",preferred(g,g.getString("type"))).put("kind",g.getString("type")).put("note",name).put("auto",metadata(g));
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
            row.put("note",name).put("cat",preferred(g,row.getString("kind")));
        }
    }
    // A source may only occupy one slot. Matching a bank event never consumes a second wallet receipt.
    ReceiptResult accept(Payment p,long now) throws JSONException {
        prune(now);
        JSONArray candidates=new JSONArray();
        JSONObject match=null;
        String ns=namespace(p.source);
        for(int i=groups.length()-1;i>=0;i--) {
            JSONObject g=groups.getJSONObject(i);
            JSONObject events=g.getJSONObject("events");
            if(same(p.fingerprint,events.optString(p.source))) return new ReceiptResult(ReceiptResult.Event.DUPLICATE,g,null);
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
                if(events.has(p.source)) return new ReceiptResult(ReceiptResult.Event.DUPLICATE,g,null);
                match=g; candidates=new JSONArray().put(g.getString("uid")); break;
            }
            if(p.amount==0 || g.getLong("amount")!=p.amount || dt>DAY) continue;
            if(g.optBoolean("dayOnly")){
                if(!g.optBoolean("ignored")&&Instant.ofEpochMilli(p.time).atZone(ZoneId.systemDefault()).toLocalDate()
                    .equals(Instant.ofEpochMilli(g.getLong("time")).atZone(ZoneId.systemDefault()).toLocalDate()))
                    candidates.put(g.getString("uid"));
                continue;
            }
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
            if(match.optBoolean("ignored")) return new ReceiptResult(ReceiptResult.Event.IGNORED,match,null);
            boolean promote=match.has("reason") && p.reason.isEmpty() && !match.optBoolean("batch")
                    && (!match.optBoolean("transfer") || p.transfer);
            if(promote) post(match);
            else enrich(match);
            return new ReceiptResult(promote?ReceiptResult.Event.PROMOTED:ReceiptResult.Event.ENRICHED,
                    match,byId.get(match.getString("uid")));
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
        if(reason.isEmpty()) post(g);
        else g.put("reason",reason);
        return new ReceiptResult(ReceiptResult.Event.NEW,g,byId.get(g.getString("uid")));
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
                if(!byId.containsKey(target) || !contains(g.getJSONArray("candidates"),target))
                    throw new JSONException("target");
                if(dest==null){dest=link(byId.get(target));groups.put(dest);}
                if(g.optBoolean("batch"))dest.put("edited",true);
                if(dest.optBoolean("dayOnly")&&!g.optBoolean("dayOnly"))dest.put("time",g.getLong("time")).remove("dayOnly");
                for(String key:new String[]{"bank","channel","merchant","tail","funding"}) fill(dest,key,g.optString(key));
                if(g.optBoolean("transfer"))dest.put("transfer",true);
                for(String key:new String[]{"events","orders","proofs"}) {
                    if(!g.has(key))continue;
                    if(!dest.has(key))dest.put(key,new JSONObject());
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
            for(int i=groups.length()-1;i>=0;i--)groups.remove(i);
            local.put("history",new JSONObject());
        } else if(op.equals("budget")) {
            book.put("budgets",cmd.getJSONObject("budgets"));
        } else if(op.equals("delete")) {
            rows.remove(index(id));
            history.remove(id);
            if(g!=null) ignore(g);
        } else if(op.equals("save")) {
            JSONObject r=cmd.getJSONObject("row");
            String previous="";
            if(cmd.optBoolean("pending")) {
                if(g==null || !g.has("reason")) throw new JSONException("pending");
                g.remove("reason"); g.remove("candidates");
                g.put("edited",true);
                previous=preferred(g,r.getString("kind"));
                rows.put(r.put("uid",id).put("auto",metadata(g)));
                byId.put(id,r);
            } else if(!id.isEmpty()) {
                int i=index(id);
                JSONObject old=rows.getJSONObject(i);
                previous=old.getString("cat");
                if(old.has("auto")) r.put("auto",old.getJSONObject("auto"));
                if(g!=null) g.put("edited",true);
                rows.put(i,r.put("uid",id));
            } else rows.put(r.put("uid",newId()));
            if(r.has("auto") && ("out".equals(r.getString("kind"))||r.getJSONObject("auto").optBoolean("transfer")) && !previous.equals(r.getString("cat"))) {
                String k=memoryKey(r.getJSONObject("auto"),r.getString("kind"));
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
                    .put("note",g.optString("note",g.optString("merchant")))
                    .put("amount",g.getLong("amount")).put("kind",income?"in":"out")
                    .put("cat",g.optString("cat",preferred(g,g.getString("type")))).put("candidates",g.optJSONArray("candidates")));
        }
        return new JSONObject().put("revision",revision).put("rows",rows).put("budgets",book.getJSONObject("budgets"))
                .put("version",1).put("pending",pending).put("memory",memory);
    }
}
