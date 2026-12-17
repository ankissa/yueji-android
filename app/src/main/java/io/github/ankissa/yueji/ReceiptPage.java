package io.github.ankissa.yueji;

import android.accessibilityservice.AccessibilityService;
import android.view.accessibility.*;
import android.content.Intent;
import android.os.*;
import java.util.concurrent.*;
import java.util.UUID;

/** Passive wallet result listener and owner of the separate opt-in manual scan. */
public final class ReceiptPage extends AccessibilityService {
    private int window=-1;
    private BillScan owned;
    private long until;
    private boolean collected;
    private String token="", packageName="";
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService reader=Executors.newSingleThreadExecutor();
    private final Runnable read=this::attempt;
    private boolean reading,scheduled;
    private int tries;
    private void reset(){
        main.removeCallbacks(read);
        window=-1;token="";reading=false;scheduled=false;tries=0;collected=false;
    }
    @Override protected void onServiceConnected() {
        LedgerStore s=LedgerStore.get(this);
        if(s.scanner!=null)s.scanner.stop("服务重连，已停止");
        reset();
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
        reset();
        if(owned==null||s.scanner!=owned)return;
        owned.stop("服务连接中断，已停止检测");
        owned=null;s.scanner=null;s.pagesConnected=false;
        s.refresh();
    }
    @Override public void onDestroy(){disconnect(LedgerStore.get(this));reader.shutdownNow();super.onDestroy();}
    @Override public void onInterrupt() {
        reset();
        if(owned!=null)owned.stop("服务已中断");
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        String pkg=String.valueOf(event.getPackageName());
        boolean wx=Payment.WX.equals(pkg);
        if(!wx && !Payment.ALI.equals(pkg)) {reset();return;}
        LedgerStore s=LedgerStore.get(this);
        String source=wx?"wxPage":"aliPage";
        if(!s.allowed(source)||owned==null||owned.active()) {reset();return;}
        long now=SystemClock.elapsedRealtime();
        if(event.getEventType()==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            String cls=String.valueOf(event.getClassName());
            CaptureRules.Window kind=CaptureRules.window(wx,cls);
            if(kind==CaptureRules.Window.CLOSE){reset();return;}
            // A neutral dialog cannot start a session or move it to a different window.
            if(kind==CaptureRules.Window.PAYMENT && (window!=event.getWindowId() || now>until || !packageName.equals(pkg))) {
                reset();
                token=UUID.randomUUID().toString();
                until=now+30000;
                window=event.getWindowId();
                packageName=pkg;
            }
        }
        if(collected || window<0 || event.getWindowId()!=window || !pkg.equals(packageName) || now>until) return;
        if(!reading && !scheduled)schedule();
    }
    private void schedule(){
        scheduled=true;
        main.postDelayed(read,600);
    }
    private void attempt(){
        scheduled=false;
        LedgerStore store=LedgerStore.get(this);
        String source=Payment.WX.equals(packageName)?"wxPage":"aliPage";
        if(window<0||collected||reading||SystemClock.elapsedRealtime()>until||owned==null||
                owned.active()||!store.allowed(source))return;
        final String id=token,pkg=packageName;
        final int expected=window;
        reading=true;
        tries++;
        reader.execute(()->{
            Payment parsed=null;
            try{
                String text=readText(pkg,expected);
                if(text!=null)parsed=Payment.parse(source,text,System.currentTimeMillis(),id);
            }catch(RuntimeException ignored){}
            Payment result=parsed;
            main.post(()->{
                if(!id.equals(token))return;
                reading=false;
                if(owned==null||owned.active()||!store.allowed(source)||SystemClock.elapsedRealtime()>until)return;
                if(result!=null && (result.amount>0||tries>=3)){
                    collected=true;
                    reader.execute(()->store.savePayment(result));
                }else if(tries<3)schedule();
                else if(tries==3)store.diagnostic(source,"未读到完整付款结果，可用截图查漏");
            });
        });
    }
    private String readText(String pkg,int expected){
        AccessibilityNodeInfo root=getRootInActiveWindow();
        if(root==null)return null;
        try {
            if(root.getWindowId()!=expected || !pkg.equals(String.valueOf(root.getPackageName())))return null;
            StringBuilder text=new StringBuilder();
            if(!collect(root,text,new int[]{300},0) || text.length()==0)return null;
            return text.toString();
        }finally{root.recycle();}
    }
    private boolean collect(AccessibilityNodeInfo node,StringBuilder out,int[] left,int depth) {
        if(depth>16 || --left[0]<0 || out.length()>1500 || node.isPassword() || node.isEditable()) return false;
        if(node.isVisibleToUser()) {
            CharSequence label=node.getText();
            if(label==null||label.length()==0) label=node.getContentDescription();
            if(label!=null && label.length()>0 && label.length()<160) {
                String line=label.toString().trim();
                if(out.length()!=0 || !line.matches("返回|关闭|完成|微信支付|支付宝|支付结果|")) {
                    if(out.length()==0 && !line.matches("(?:支付成功|付款成功|已支付成功|交易成功)(?:[\\s¥￥].*)?")) return false;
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
