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
        if(!Arrays.asList(Payment.OPTIONS).contains(k)) return notifications.option(k,value);
        if(!prefs.edit().putBoolean(k,value).commit()) return false;
        if(value && !connected) rebind();
        return true;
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
    void receive(String source,String text,long time,String event) {
        if(!allowed(source)) return;
        worker.execute(()-> {
            String result;
            try {
                Payment p=Payment.parse(source,text,time,event);
                if(p==null) return;
                result=record(p);
                if(result.isEmpty()) return;
            } catch(Exception e) { result="识别或保存失败，请核对账本与剩余空间"; }
            prefs.edit().putString("last",result).putLong("at",System.currentTimeMillis()).apply();
            refresh();
        });
    }
}
