package io.github.ankissa.yueji;

import android.app.*;
import android.content.*;
import android.service.notification.StatusBarNotification;
import java.util.Arrays;
import org.json.*;

final class ReceiptNotifications {
    static final String ACTION="io.github.ankissa.yueji.RECEIPT.";
    static final String HEALTH_ACTION="io.github.ankissa.yueji.HEALTH";
    private static final String HEALTH="health";
    private static final String RECORDED="recorded", REVIEW="review";
    private static final int ID=1;
    private final Context app;
    private final NotificationManager manager;
    private final SharedPreferences prefs;

    ReceiptNotifications(Context app,SharedPreferences prefs) {
        this.app=app;
        this.prefs=prefs;
        manager=app.getSystemService(NotificationManager.class);
    }
    void channels() {
        NotificationChannel recorded=new NotificationChannel(RECORDED,"已记录",NotificationManager.IMPORTANCE_LOW);
        recorded.setSound(null,null);
        recorded.enableVibration(false);
        NotificationChannel review=new NotificationChannel(REVIEW,"待确认",NotificationManager.IMPORTANCE_DEFAULT);
        for(NotificationChannel c:Arrays.asList(recorded,review)) c.setLockscreenVisibility(Notification.VISIBILITY_PRIVATE);
        manager.createNotificationChannels(Arrays.asList(recorded,review));
    }
    private boolean available(String id) {
        NotificationChannel c=manager.getNotificationChannel(id);
        return c==null || c.getImportance()!=NotificationManager.IMPORTANCE_NONE;
    }
    void health(String issue){
        try{
            if(issue.isEmpty()){manager.cancel(2);return;}
            if(!manager.areNotificationsEnabled())return;
            manager.createNotificationChannel(new NotificationChannel(HEALTH,"自动记账权限提醒",NotificationManager.IMPORTANCE_DEFAULT));
            if(!available(HEALTH))return;
            Intent open=new Intent(app,MainActivity.class).setAction(HEALTH_ACTION);
            manager.notify(2,new Notification.Builder(app,HEALTH)
                .setSmallIcon(app.getResources().getIdentifier("receipt_icon","drawable",app.getPackageName()))
                .setContentTitle("请检查月记自动记账").setContentText(issue+"，点击检查")
                .setContentIntent(PendingIntent.getActivity(app,0,open,PendingIntent.FLAG_IMMUTABLE))
                .setOnlyAlertOnce(true).setAutoCancel(true).build());
        }catch(RuntimeException ignored){}
    }
    private boolean enabled(String key) { return prefs.getBoolean(key,!"alerts".equals(key)); }
    void status(JSONObject s) throws JSONException {
        for(String key:new String[]{"alerts","alertRecorded","alertReview"}) s.put(key,enabled(key));
        try {
            s.put("canPost",manager.areNotificationsEnabled()).put("recordedChannel",available(RECORDED))
                    .put("reviewChannel",available(REVIEW)).put("healthChannel",available(HEALTH));
        } catch(RuntimeException e) { s.put("canPost",false); }
    }
    boolean option(String key,boolean value) {
        if(!Arrays.asList("alerts","alertRecorded","alertReview").contains(key)) return false;
        if(!prefs.edit().putBoolean(key,value).commit()) return false;
        try {
            if(value) channels();
            else {
                String channel="alertRecorded".equals(key)?RECORDED:REVIEW;
                for(StatusBarNotification n:manager.getActiveNotifications())
                    if(n.getId()==ID && ("alerts".equals(key) || channel.equals(n.getNotification().getChannelId())))
                        manager.cancel(n.getTag(),ID);
            }
        } catch(RuntimeException ignored) {}
        return true;
    }
    void changed(String op,String uid) {
        if("restore".equals(op)) manager.cancelAll();
        else if(!uid.isEmpty() && Arrays.asList("save","delete","ignore","merge").contains(op)) manager.cancel(uid,ID);
    }
    void post(ReceiptResult r) {
        if(!enabled("alerts") || !manager.areNotificationsEnabled() || r.event==ReceiptResult.Event.IGNORED) return;
        if(manager.getNotificationChannel(RECORDED)==null || manager.getNotificationChannel(REVIEW)==null) channels();
        StatusBarNotification previous=null;
        if(r.event!=ReceiptResult.Event.NEW) {
            for(StatusBarNotification n:manager.getActiveNotifications())
                if(n.getId()==ID && r.uid.equals(n.getTag())) { previous=n; break; }
        }
        ReceiptResult.Delivery delivery=r.delivery(enabled("alertRecorded") && available(RECORDED),
                enabled("alertReview") && available(REVIEW),previous!=null);
        if(delivery==ReceiptResult.Delivery.NONE) return;
        if(delivery==ReceiptResult.Delivery.CANCEL) { manager.cancel(r.uid,ID); return; }
        // Use the ledger UUID for both Android identities. Extras alone don't distinguish PendingIntents.
        Intent open=new Intent(app,MainActivity.class).setAction(ACTION+r.uid);
        PendingIntent tap=PendingIntent.getActivity(app,0,open,PendingIntent.FLAG_IMMUTABLE);
        String channel=r.pending?REVIEW:RECORDED;
        int icon=app.getResources().getIdentifier("receipt_icon","drawable",app.getPackageName());
        Notification redacted=new Notification.Builder(app,channel).setSmallIcon(icon)
                .setContentTitle(r.title()).setVisibility(Notification.VISIBILITY_PUBLIC).build();
        Notification.Builder b=new Notification.Builder(app,channel).setSmallIcon(icon)
                .setContentTitle(r.title()).setContentText(r.summary())
                .setStyle(new Notification.BigTextStyle().bigText(r.summary()+"\n"+r.detail()))
                .setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(redacted)
                .setContentIntent(tap).setAutoCancel(true).setOnlyAlertOnce(true);
        if(previous!=null) b.setWhen(previous.getNotification().when);
        manager.notify(r.uid,ID,b.build());
    }
}
