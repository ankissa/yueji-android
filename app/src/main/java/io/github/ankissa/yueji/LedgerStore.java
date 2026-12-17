package io.github.ankissa.yueji;

import android.app.NotificationManager;
import android.content.*;
import android.service.notification.NotificationListenerService;
import android.util.AtomicFile;
import java.nio.charset.StandardCharsets;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** All activities and services live in one process. Lock the entire read/modify/write cycle. */
final class LedgerStore extends LedgerTransactions {
    private static LedgerStore instance;
    static synchronized LedgerStore get(Context c) {
        if(instance==null) instance=new LedgerStore(c.getApplicationContext());
        return instance;
    }
    private final Context app;
    private final AtomicFile file;
    private final SharedPreferences prefs;
    final ReceiptNotifications notifications;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    volatile Runnable observer;
    volatile boolean connected, pagesConnected;
    volatile BillScan scanner;
    private LedgerStore(Context c) {
        app=c;
        file=new AtomicFile(new File(c.getFilesDir(),"ledger.json"));
        prefs=c.getSharedPreferences("automation",Context.MODE_PRIVATE);
        notifications=new ReceiptNotifications(app,prefs);
    }
    void refresh() {
        Runnable cb=observer;
        if(cb!=null) cb.run();
    }
    boolean allowed(String source) {
        if(source.isEmpty() || !prefs.getBoolean("enabled",false)) return false;
        if(source.endsWith("Page") && !prefs.getBoolean("pages",false)) return false;
        if(source.endsWith("Wx") && !prefs.getBoolean(source,false)) return false;
        return prefs.getBoolean(AutoBook.namespace(source),false);
    }
    synchronized boolean option(String k,boolean value) {
        if("clearLog".equals(k))return prefs.edit().remove("log").remove("at").remove("last").commit();
        if(!Arrays.asList(Payment.OPTIONS).contains(k)) return notifications.option(k,value);
        if(!prefs.edit().putBoolean(k,value).commit()) return false;
        checkHealth();
        return true;
    }
    void checkHealth(){
        boolean enabled=prefs.getBoolean("enabled",false);
        boolean wallets=allowed("wx")||allowed("ali");
        boolean selected=wallets||allowed("boc")||allowed("cmb");
        boolean scheduled=HealthJob.update(app,enabled&&selected);
        String issue=CaptureRules.issue(selected,granted(),wallets&&prefs.getBoolean("pages",false),pageGrant());
        prefs.edit().putLong("checked",System.currentTimeMillis()).putString("issue",issue)
                .putBoolean("scheduled",scheduled).apply();
        notifications.health(prefs.getBoolean("health",false)?issue:"");
        if(enabled)rebind();
    }
    private ComponentName listener() { return new ComponentName(app,ReceiptListener.class); }
    private boolean granted() {
        try {
            if(android.os.Build.VERSION.SDK_INT<27) {
                String services=android.provider.Settings.Secure.getString(app.getContentResolver(),"enabled_notification_listeners");
                if(services!=null) for(String service:services.split(":"))
                    if(listener().equals(ComponentName.unflattenFromString(service))) return true;
                return connected;
            }
            return app.getSystemService(NotificationManager.class).isNotificationListenerAccessGranted(listener());
        }
        catch(RuntimeException e) { return false; }
    }
    void rebind() {
        if(!connected && prefs.getBoolean("enabled",false) && granted()) {
            try { NotificationListenerService.requestRebind(listener()); }
            catch(RuntimeException ignored) {}
        }
    }
    // A system grant can outlive the service process. Never treat a lost binder as a revoked grant.
    private String pageGrant(){
        if(pagesConnected)return "enabled";
        try{
            String list=android.provider.Settings.Secure.getString(app.getContentResolver(),
                android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if(list==null)return "unknown";
            ComponentName page=new ComponentName(app,ReceiptPage.class);
            for(String key:list.split(":"))if(page.equals(ComponentName.unflattenFromString(key)))return "enabled";
            return "disabled";
        }catch(RuntimeException e){return "unknown";}
    }
    String status() {
        try {
            JSONObject s=new JSONObject();
            for(String k:Payment.OPTIONS) s.put(k,prefs.getBoolean(k,false));
            notifications.status(s);
            s.put("checked",prefs.getLong("checked",0)).put("issue",prefs.getString("issue",""))
                .put("scheduled",prefs.getBoolean("scheduled",false)).put("log",log());
            return s.put("access",granted()).put("listening",connected).put("pageService",pagesConnected).put("pageGrant",pageGrant())
                    .put("last",prefs.getString("last","")).put("at",prefs.getLong("at",0)).toString();
        } catch(JSONException e) { return "{}"; }
    }
    @Override String readFile() throws IOException {
        try { return new String(file.readFully(),StandardCharsets.UTF_8); }
        catch(FileNotFoundException e) {
            if(file.getBaseFile().exists() || new File(file.getBaseFile()+".bak").exists()) throw e;
            return "";
        }
    }
    @Override void writeFile(byte[] bytes) throws IOException {
        FileOutputStream out=file.startWrite();
        try {
            out.write(bytes);
            out.getFD().sync();
            file.finishWrite(out);
        } catch(IOException e) { file.failWrite(out); throw e; }
        if(!Arrays.equals(file.readFully(),bytes)) throw new IOException("verify");
    }
    @Override void afterReceipt(ReceiptResult result) { notifications.post(result); }
    @Override void afterChange(String op,String uid) { notifications.changed(op,uid); }
    private JSONArray log(){
        try{return new JSONArray(prefs.getString("log","[]"));}catch(JSONException e){return new JSONArray();}
    }
    // Only a fixed source code, status and time are retained. No amounts, parties or original text.
    synchronized void diagnostic(String source,String status){
        if(!allowed(source))return;
        try{
            long now=System.currentTimeMillis();
            JSONArray list=log();
            while(list.length()>=20)list.remove(0);
            list.put(new JSONObject().put("source",source).put("status",status).put("time",now));
            prefs.edit().putString("log",list.toString()).putString("last",status).putLong("at",now).apply();
        }catch(JSONException ignored){}
    }
    void receive(String source,String text,long time,String event) {
        if(!allowed(source)) return;
        worker.execute(()-> {
            if(!allowed(source))return;
            Payment p;
            try{p=Payment.parse(source,text,time,event);}
            catch(RuntimeException e){diagnostic(source,"识别失败，请核对账单");return;}
            if(p!=null)savePayment(p);
            else if(Payment.summary(text))diagnostic(source,"已跳过收支汇总");
            else if(Payment.has(text,"支付|付款|扣款|续费|代扣|扣费|消费|转账|收款"))
                diagnostic(source,"未识别到已完成的单笔交易");
        });
    }
    void savePayment(Payment p){
        String result;
        try {
            synchronized(this){
                if(!allowed(p.source))return;
                p.applyTransferSetting(prefs.getBoolean("transfers",false));
                result=record(p);
            }
            if(result.isEmpty()){diagnostic(p.source,"已跳过重复提醒");return;}
        }catch(Exception e){result="保存失败，请核对账本与剩余空间";}
        diagnostic(p.source,result);
        refresh();
    }
}
