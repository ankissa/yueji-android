package io.github.ankissa.yueji;

import java.time.*;
import java.util.*;
import org.json.*;

/** Dry run on a private book. Only the exact reviewed copy may be committed. */
final class Reconcile {
    final AutoBook book;
    final String revision, ticket=AutoBook.newId();
    final JSONArray preview=new JSONArray();
    final Map<Long,List<JSONObject>> amounts=new HashMap<>();
    final Map<String,List<JSONObject>> orders=new HashMap<>();
    final Map<String,JSONObject> proofs=new HashMap<>();
    final Set<String> active=new HashSet<>();
    final Set<String> screenshotIds=new HashSet<>();
    final long now=System.currentTimeMillis();

    static String date(long t){return Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()).toLocalDate().toString();}
    static <T> void index(Map<T,List<JSONObject>> map,T key,JSONObject g){
        List<JSONObject> list=map.computeIfAbsent(key,x->new ArrayList<>());
        if(!list.contains(g))list.add(g);
    }
    void ids(JSONObject g)throws JSONException{
        JSONObject o=g.getJSONObject("orders"),p=g.optJSONObject("proofs");
        for(Iterator<String> it=o.keys();it.hasNext();){
            String k=it.next();index(orders,k+":"+o.getString(k),g);
        }
        if(p!=null)for(Iterator<String> it=p.keys();it.hasNext();)proofs.put(it.next(),g);
    }
    void track(JSONObject g)throws JSONException{index(amounts,g.getLong("amount"),g);ids(g);}
    Reconcile(String raw,List<Bill> bills,JSONObject changes)throws JSONException{
        book=new AutoBook(raw);
        revision=book.local.optString("revision","initial");
        book.prune(now);
        for(int i=0;i<book.groups.length();i++){
            JSONObject g=book.groups.getJSONObject(i);
            if(g.optBoolean("ignored"))continue;
            String id=g.getString("uid");
            JSONObject row=book.byId.get(id);
            if(row!=null)g.put("amount",row.getLong("amount")).put("type",row.getString("kind"));
            active.add(id);track(g);
        }
        for(JSONObject r:book.byId.values())if(!active.contains(r.getString("uid")))track(book.link(r));
        // Prefer wallets' descriptions. Keep stable input indices for edits and deselection.
        List<Bill> items=new ArrayList<>();
        for(int i=0;i<bills.size();i++)items.add(bills.get(i).edit(changes.optJSONObject(""+i)));
        Map<Long,List<Bill>> peers=new HashMap<>();
        for(int i=0;i<items.size();i++)if(!off(changes,i)){
            Bill b=items.get(i);peers.computeIfAbsent(b.amount,k->new ArrayList<>()).add(b);
        }
        for(int bank=0;bank<=1;bank++)for(int i=0;i<items.size();i++){
            Bill b=items.get(i);
            if(b.source.matches("cmb|boc")!=(bank==1))continue;
            JSONObject v=new JSONObject().put("i",i).put("date",b.date.toString()).put("clock",b.clock==null?"":b.clock.toString())
                .put("source",b.source).put("amount",b.amount).put("cat",b.category(book)).put("note",b.note)
                .put("merchant",b.merchant).put("bank",b.bank).put("channel",b.channel);
            if(b.screenshot)v.put("screenshot",true);
            if(off(changes,i))v.put("state","off");
            else apply(b,v,peers.get(b.amount));
            preview.put(v);
        }
        book.prune(now);
    }
    static boolean off(JSONObject changes,int i){JSONObject e=changes.optJSONObject(""+i);return e!=null&&e.optBoolean("off");}
    static boolean source(JSONObject g,String s)throws JSONException{
        for(Iterator<String> it=g.getJSONObject("events").keys();it.hasNext();)if(AutoBook.namespace(it.next()).equals(s))return true;
        return false;
    }
    static boolean nearby(Bill b,JSONObject g)throws JSONException{
        if(b.clock==null||g.optBoolean("dayOnly"))return false;
        return Math.abs(b.time()-g.getLong("time"))<=AutoBook.NEAR;
    }
    static boolean strong(Bill b,JSONObject g)throws JSONException{
        if(!nearby(b,g)||g.has("candidates")||source(g,b.source))return false;
        String a=AutoBook.merchantKey(b.merchant),c=AutoBook.merchantKey(g.optString("merchant"));
        if(AutoBook.conflict(a,c))return false;
        boolean route=AutoBook.same(b.channel,g.optString("channel"))||AutoBook.same(b.bank,g.optString("bank"));
        return route&&AutoBook.same(a,c);
    }
    static boolean competing(Bill b,JSONObject g,List<Bill> peers)throws JSONException{
        for(Bill p:peers)if(p!=b&&p.source.equals(b.source)&&!AutoBook.same(p.order,b.order)&&
                !AutoBook.same(p.proof,b.proof)&&strong(p,g))return true;
        return false;
    }
    void apply(Bill b,JSONObject v,List<Bill> peers)throws JSONException{
        if(b.time()<0||b.time()>7258118400000L)throw new JSONException("unsupported date");
        Set<JSONObject> exact=new LinkedHashSet<>(),possible=new LinkedHashSet<>();
        if(!b.proof.isEmpty()&&proofs.containsKey(b.proof))exact.add(proofs.get(b.proof));
        if(!b.order.isEmpty())exact.addAll(orders.getOrDefault(b.source+":"+b.order,Collections.emptyList()));
        JSONObject match=null;
        if(exact.size()==1){
            JSONObject g=exact.iterator().next();
            if(g.getLong("amount")==b.amount&&b.kind.equals(g.getString("type")))match=g;
        }
        if(exact.isEmpty()){
            for(JSONObject g:amounts.getOrDefault(b.amount,Collections.emptyList())){
                if(b.kind.equals("in")!=g.getString("type").equals("in"))continue;
                if(AutoBook.conflict(b.order,g.getJSONObject("orders").optString(b.source)))continue;
                if(AutoBook.conflict(b.channel,g.optString("channel"))||AutoBook.conflict(b.bank,g.optString("bank")))continue;
                JSONObject row=book.byId.get(g.getString("uid"));
                String d=row==null?date(g.getLong("time")):row.getString("date");
                if(!nearby(b,g)&&(!d.equals(b.date.toString())||b.clock!=null&&!g.optBoolean("dayOnly")))continue;
                possible.add(g);
            }
            if(possible.size()==1){
                JSONObject g=possible.iterator().next();
                if(!b.screenshot&&!screenshotIds.contains(g.getString("uid"))&&strong(b,g)&&!competing(b,g,peers)&&b.kind.equals(g.getString("type"))&&
                        (b.reason.isEmpty()||g.has("reason")))match=g;
            }
        }else possible.addAll(exact);
        if(match!=null){
            String id=match.getString("uid");
            JSONObject r=book.byId.get(id);
            v.put("state","duplicate").put("reason",r==null?"已在待确认列表":"合并到 "+r.getString("date")+" · "+r.optString("note",r.optString("cat")));
            attach(match,b);
            if(r!=null){
                match.put("edited",true);
                r.put("auto",AutoBook.metadata(match));
                book.remember(match);
            }
            return;
        }
        String uid=AutoBook.newId();
        if(b.screenshot)screenshotIds.add(uid);
        JSONObject g=new JSONObject().put("uid",uid).put("batch",true).put("type",b.kind).put("time",b.time())
            .put("amount",b.amount).put("dayOnly",b.clock==null).put("seen",Math.min(now,b.time())).put("edited",true)
            .put("events",new JSONObject()).put("orders",new JSONObject()).put("note",b.note).put("cat",b.category(book));
        attach(g,b);
        book.groups.put(g);
        index(amounts,b.amount,g);
        if(!possible.isEmpty()||!b.reason.isEmpty()){
            String reason=b.reason;
            if(!possible.isEmpty()){
                JSONArray refs=new JSONArray();
                for(JSONObject other:possible)if(refs.length()<50)refs.put(other.getString("uid"));
                g.put("candidates",refs);
                reason="疑似重复，请核对"+(reason.isEmpty()?"":" · "+reason);
            }
            g.put("reason",reason);
            v.put("state",possible.isEmpty()?"review":"maybe").put("reason",reason);
        }else{
            JSONObject r=new JSONObject().put("uid",uid).put("date",b.date.toString()).put("kind",b.kind)
                .put("cat",b.category(book)).put("note",b.note).put("amount",b.amount).put("auto",AutoBook.metadata(g));
            book.rows.put(r);book.byId.put(uid,r);
            v.put("state","new");
        }
    }
    void attach(JSONObject g,Bill b)throws JSONException{
        AutoBook.fill(g,"merchant",b.merchant);
        AutoBook.fill(g,"bank",b.bank);AutoBook.fill(g,"channel",b.channel);
        if(g.optBoolean("dayOnly")&&b.clock!=null)g.put("time",b.time()).remove("dayOnly");
        AutoBook.fill(g.getJSONObject("events"),b.source,Payment.hash(b.key()));
        AutoBook.fill(g.getJSONObject("orders"),b.source,b.order);
        if(!b.proof.isEmpty()){
            if(!g.has("proofs"))g.put("proofs",new JSONObject());
            if(g.getJSONObject("proofs").length()<16)g.getJSONObject("proofs").put(b.proof,"1");
        }
        ids(g);
    }
}
