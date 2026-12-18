package io.github.ankissa.yueji;

import android.app.Notification;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.service.notification.*;

public final class ReceiptListener extends NotificationListenerService {
    @Override public void onListenerConnected() {
        LedgerStore s=LedgerStore.get(this);
        s.connected=true;
        s.refresh();
    }
    @Override public void onListenerDisconnected() {
        LedgerStore s=LedgerStore.get(this);
        s.connected=false;
        s.refresh();
        new Handler(Looper.getMainLooper()).postDelayed(s::rebind,5000);
    }
    @Override public void onDestroy() {
        LedgerStore s=LedgerStore.get(this);
        s.connected=false;
        s.refresh();
        super.onDestroy();
    }
    private static String get(Bundle b,String key) {
        CharSequence v=b.getCharSequence(key);
        return v==null || v.length()>2048?"":v.toString();
    }
    @Override public void onNotificationPosted(StatusBarNotification item) {
        try {
            String pkg=item.getPackageName();
            if(!Payment.WX.equals(pkg) && !Payment.ALI.equals(pkg) && !Payment.BOC.equals(pkg) && !Payment.CMB.equals(pkg)) return;
            LedgerStore store=LedgerStore.get(this);
            if(Payment.WX.equals(pkg) && !store.allowed("wx") && !store.allowed("bocWx") && !store.allowed("cmbWx")) return;
            if(!Payment.WX.equals(pkg) && !store.allowed(Payment.source(pkg,""))) return;
            Notification n=item.getNotification();
            if(n.extras==null || (n.flags&Notification.FLAG_GROUP_SUMMARY)!=0) return;
            String title=get(n.extras,Notification.EXTRA_TITLE);
            String source=Payment.source(pkg,title);
            if(!store.allowed(source)) return;
            if(n.extras.containsKey(Notification.EXTRA_MESSAGES))return;
            CaptureRules.Notice notice=CaptureRules.capture(title,get(n.extras,Notification.EXTRA_BIG_TEXT),
                    n.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES),
                    get(n.extras,Notification.EXTRA_TEXT),get(n.extras,Notification.EXTRA_SUB_TEXT),
                    get(n.extras,Notification.EXTRA_TITLE_BIG),get(n.extras,Notification.EXTRA_SUMMARY_TEXT));
            String body=notice.text;
            if(body.isEmpty()&&!"ali".equals(source))return;
            if(Payment.WX.equals(pkg) && Notification.CATEGORY_MESSAGE.equals(n.category)
                    && !body.matches("(?s).*(支付凭证|交易提醒|消费提醒|动账|账户|尾号|支付金额|付款金额|收款方|商户名称|自动付款|自动扣款|自动续费|代扣成功|已存入零钱|转账到账|已转账给|收款成功|成功收款).*")) return;
            long t=item.getPostTime();
            long when=n.when>0 && n.when<=t && t-n.when<86400000L?n.when:t;
            store.receive(source,notice,when,item.getKey()+"|"+when);
        } catch(RuntimeException ignored) { /* Malformed extras must not disconnect the listener. */ }
    }
}
