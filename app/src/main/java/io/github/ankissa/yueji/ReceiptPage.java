package io.github.ankissa.yueji;

import android.accessibilityservice.AccessibilityService;
import android.view.accessibility.*;
import android.content.Intent;
import android.os.SystemClock;
import java.util.UUID;

/** Passive wallet result listener and owner of the separate opt-in manual scan. */
public final class ReceiptPage extends AccessibilityService {
    private int window=-1;
    private BillScan owned;
    private long until;
    private boolean collected;
    private String token="", packageName="";
    @Override protected void onServiceConnected() {
        LedgerStore s=LedgerStore.get(this);
        if(s.scanner!=null)s.scanner.stop("服务重连，已停止");
        window=-1;
        s.scanner=owned=new BillScan(this);
        s.pagesConnected=true;
        s.refresh();
    }
    @Override public boolean onUnbind(Intent intent) {
        LedgerStore s=LedgerStore.get(this);
        disconnect(s);
        return super.onUnbind(intent);
    }
    private void disconnect(LedgerStore s){
        if(owned==null||s.scanner!=owned)return;
        owned.stop("服务连接中断，已停止检测");
        owned=null;s.scanner=null;s.pagesConnected=false;
        s.refresh();
    }
    @Override public void onDestroy(){disconnect(LedgerStore.get(this));super.onDestroy();}
    @Override public void onInterrupt() {
        window=-1;
        if(owned!=null)owned.stop("服务已中断");
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        String pkg=String.valueOf(event.getPackageName());
        boolean wx=Payment.WX.equals(pkg);
        if(!wx && !Payment.ALI.equals(pkg)) return;
        LedgerStore s=LedgerStore.get(this);
        String source=wx?"wxPage":"aliPage";
        if(!s.allowed(source)) { window=-1; return; }
        long now=SystemClock.elapsedRealtime();
        if(event.getEventType()==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            String cls=String.valueOf(event.getClassName());
            if(!(wx?cls.matches(".*\\.(?:WalletOrderInfo\\w*UI|WalletPayResult\\w*UI|WalletOrderInfoUI\\w*)"):
                    cls.matches(".*\\.(?:PayResult\\w*|PaymentResult\\w*|TradeResult\\w*|FlyBirdWindowActivity|MspContainerActivity)"))) {
                window=-1;
                return;
            }
            if(window!=event.getWindowId() || now>until || !packageName.equals(pkg)) {
                token=UUID.randomUUID().toString();
                collected=false;
                until=now+10000;
            }
            window=event.getWindowId();
            packageName=pkg;
        }
        if(collected || window<0 || event.getWindowId()!=window || !pkg.equals(packageName) || now>until) return;
        try {
            AccessibilityNodeInfo root=getRootInActiveWindow();
            if(root==null) return;
            try {
                if(root.getWindowId()!=window || !pkg.contentEquals(String.valueOf(root.getPackageName()))) return;
                StringBuilder text=new StringBuilder();
                if(!collect(root,text,new int[]{100},0) || text.length()==0) return;
                if(!Payment.has(text.toString(),"(?:¥|￥|人民币|元|实付|支付金额)") || !Payment.has(text.toString(),"\\d")) return;
                s.receive(source,text.toString(),System.currentTimeMillis(),token);
                collected=true;
            } finally { root.recycle(); }
        } catch(RuntimeException ignored) { window=-1; }
    }
    private boolean collect(AccessibilityNodeInfo node,StringBuilder out,int[] left,int depth) {
        if(depth>16 || --left[0]<0 || out.length()>1500 || node.isPassword() || node.isEditable()) return false;
        if(node.isVisibleToUser()) {
            CharSequence label=node.getText();
            if(label==null) label=node.getContentDescription();
            if(label!=null && label.length()>0 && label.length()<160) {
                String line=label.toString().trim();
                if(out.length()!=0 || !line.matches("返回|关闭|完成|微信支付|支付宝|支付结果|")) {
                    if(out.length()==0 && !line.matches("支付成功|付款成功|已支付成功|交易成功")) return false;
                    out.append(line).append('\n');
                }
            }
        }
        for(int i=0;i<node.getChildCount();i++) {
            AccessibilityNodeInfo child=node.getChild(i);
            if(child!=null) {
                try { if(!collect(child,out,left,depth+1)) return false; }
                finally { child.recycle(); }
            }
        }
        return true;
    }
}
