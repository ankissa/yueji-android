package io.github.ankissa.yueji;

import android.accessibilityservice.AccessibilityButtonController;
import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.KeyguardManager;
import android.content.*;
import android.graphics.Rect;
import android.os.*;
import android.provider.Settings;
import android.view.accessibility.*;
import android.widget.Toast;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Only explicit actions initiate a short read. No event text or previous page is cached. */
public final class ProbeService extends AccessibilityService {
    static ProbeService live;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final AccessibilityButtonController.AccessibilityButtonCallback button=
        new AccessibilityButtonController.AccessibilityButtonCallback() {
            @Override public void onClicked(AccessibilityButtonController controller) {
                trigger(ProbeService.this,"无障碍快捷方式");
            }
        };
    private final BroadcastReceiver screen=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent i){ clear(); }
    };
    private boolean registered;
    private long armedUntil,started;
    private String via;
    private volatile int generation;
    private int window;
    private boolean capturing,checkSafety,imageBlocked;
    private ResultPanel panel;
    private boolean trackingEditor;
    private final Runnable expire=()->{panelStatus("预览超时");clear();};
    void extendPreview(){
        main.removeCallbacks(expire);
        main.postDelayed(expire,120000);
    }

    // A focused editor can become the active accessibility window. While editing
    // only, check the id of the application behind it, without reading its nodes.
    void trackEditor(boolean enable){
        if(trackingEditor==enable)return;
        try{setWindowTracking(enable);}
        catch(RuntimeException e){if(enable)throw e;}
    }
    private void setWindowTracking(boolean enable){
        int flag=AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
        AccessibilityServiceInfo info=getServiceInfo();
        if(info==null)return;
        if(enable && (info.flags & flag)!=0)return;
        info.flags=enable?info.flags|flag:info.flags&~flag;
        setServiceInfo(info);
        trackingEditor=enable;
    }
    private boolean walletBehindEditor(){
        java.util.List<AccessibilityWindowInfo> windows=getWindows();
        try{
            for(AccessibilityWindowInfo w:windows){
                if(w.getType()==AccessibilityWindowInfo.TYPE_APPLICATION)return w.getId()==window;
            }
            return false;
        }finally{for(AccessibilityWindowInfo w:windows)w.recycle();}
    }
    // Main thread only. No platform exception messages, node content, names or amounts.
    private static final java.util.ArrayDeque<String> reports=new java.util.ArrayDeque<>();
    static String report(){return String.join("\n",reports);}
    static void forget(){reports.clear();}
    // Call only with fixed labels. Never log a note, timestamp, id or exception.
    void panelStatus(String status){
        if(reports.isEmpty())return;
        String line=reports.removeLast();
        int start=line.indexOf(" · 浮窗");
        reports.addLast((start<0?line:line.substring(0,start))+" · 浮窗"+status);
    }
    private int attempts,visited,visible,skipped,descriptions,labels,missing;
    private boolean retried,extraViews;
    private String app,amountInfo,stop;

    private String summary(ProbeResult result){
        if(capturing)return "微信 文字→OCR "+("OCR-OK".equals(stop)?"OK":stop)+" ×"+attempts+" 节点"+visited;
        String code=result.cents>0?"OK":!stop.isEmpty()?stop:
            ProbeResult.EMPTY.equals(result.status)?(visited==1?"E1":visible==0?"E2":"E3"):
            ProbeResult.LOST.equals(result.status)?"W0":ProbeResult.AMOUNT.equals(result.status)?"A0":
            ProbeResult.UNSAFE.equals(result.status)?"P0":"F0";
        return app+" "+code+" ×"+attempts+(extraViews?" 扩":"")+" 节点"+visited+" 可见"+visible+
            " 文"+labels+" 描"+descriptions+" 输入"+skipped+" 缺"+missing+amountInfo;
    }

    // Include additional layout nodes only on a bounded retry of an opted-in foreground read.
    private void extra(boolean enable){
        if(extraViews==enable)return;
        try{
            AccessibilityServiceInfo info=getServiceInfo();
            if(info==null)return;
            int flag=AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS;
            if(enable && (info.flags & flag)!=0)return;
            info.flags=enable?info.flags|flag:info.flags&~flag;
            setServiceInfo(info);
            extraViews=enable;
        }catch(RuntimeException ignored){} // Some ROMs keep the original configuration.
    }
    private void fresh(){
        if(Build.VERSION.SDK_INT>=33)try{clearCache();}catch(RuntimeException ignored){}
    }
    private boolean retry(PaymentView page){
        if(!page.extended || retried || elapsed()>1700)return false;
        retried=true;
        extra(true);
        main.postDelayed(this::attempt,280);
        return true;
    }

    static boolean granted(Context c) {
        if(live!=null) return true;
        try {
            String ids=Settings.Secure.getString(c.getContentResolver(),Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            ComponentName expected=new ComponentName(c,ProbeService.class);
            if(ids!=null) for(String id:ids.split(":"))
                if(expected.equals(ComponentName.unflattenFromString(id))) return true;
        } catch(RuntimeException ignored) {}
        return false;
    }
    boolean buttonAvailable() {
        try {return getAccessibilityButtonController().isAccessibilityButtonAvailable();}
        catch(RuntimeException e){return false;}
    }
    boolean armed(){return SystemClock.elapsedRealtime()<armedUntil;}
    void arm(boolean on){armedUntil=on?SystemClock.elapsedRealtime()+600000:0;}

    @Override protected void onServiceConnected() {
        live=this;
        if(!registered) {
            registerReceiver(screen,new IntentFilter(Intent.ACTION_SCREEN_OFF));
            registered=true;
        }
        try {getAccessibilityButtonController().registerAccessibilityButtonCallback(button,main);}
        catch(RuntimeException ignored) {}
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent event) {} // No passive collection.
    @Override public void onInterrupt(){clear();}
    @Override public boolean onUnbind(Intent i){disconnect();return super.onUnbind(i);}
    // Let any cancelled buffer-cleanup job drain even when the service is disconnected.
    @Override public void onDestroy(){disconnect();worker.shutdown();super.onDestroy();}
    private void disconnect(){
        if(live==this)live=null;
        arm(false);
        clear();
        if(registered){unregisterReceiver(screen);registered=false;}
        try {getAccessibilityButtonController().unregisterAccessibilityButtonCallback(button);}
        catch(RuntimeException ignored) {}
    }
    private void clear() {
        generation++;
        capturing=false;
        main.removeCallbacksAndMessages(null);
        extra(false);
        if(panel!=null){panel.close();panel=null;}
        try{trackEditor(false);}catch(RuntimeException ignored){}
    }
    static boolean locked(Context c){
        return c.getSystemService(KeyguardManager.class).isKeyguardLocked() ||
            !c.getSystemService(PowerManager.class).isInteractive();
    }
    static void toast(Context c,String text){
        Toast.makeText(c.getApplicationContext(),text,Toast.LENGTH_LONG).show();
    }
    static void trigger(Context c,String via) {
        if(locked(c)){toast(c,"请解锁后在目标页面重新触发");return;}
        ProbeService s=live;
        if(s==null){
            toast(c,granted(c)?"无障碍已授权，服务未连接。请检查后台限制。":"请先打开「月记·快捷测试」并授权无障碍");
            return;
        }
        s.start(via);
    }
    private void start(String via) {
        if(capturing){toast(this,"微信识别中，请稍候");return;}
        if(panel!=null && previewActive()){toast(this,"请先处理当前结果");return;}
        clear();
        this.via=via;
        started=SystemClock.elapsedRealtime();
        window=-1;
        attempts=visited=visible=skipped=descriptions=labels=missing=0;
        retried=false;
        app="窗口";amountInfo=stop="";
        if("控制中心".equals(via) && Build.VERSION.SDK_INT>=31) {
            try {performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE);}
            catch(RuntimeException ignored) {}
        }
        main.postDelayed(this::attempt,200);
    }
    private long elapsed(){return SystemClock.elapsedRealtime()-started;}
    private void attempt() {
        if(locked(this) || live!=this){clear();return;}
        if(elapsed()>2600){show(ProbeResult.lost());return;}
        AccessibilityNodeInfo root=null;
        String channel="";
        try {
            fresh();
            root=getRootInActiveWindow();
            if(root!=null) {
                channel=ProbeResult.channel(String.valueOf(root.getPackageName()),Sample.visible);
                if(window!=-1 && window!=root.getWindowId()){
                    show(ProbeResult.lost());return;
                }
                if(!channel.isEmpty()){
                    if(window!=-1 && !app.equals(channel)){show(ProbeResult.lost());return;}
                    app=channel;
                    window=root.getWindowId();
                    attempts++;
                    visited=visible=skipped=descriptions=labels=missing=0;
                    stop=amountInfo="";
                    if(attempts>1 && Build.VERSION.SDK_INT<33 && !root.refresh()){
                        show(ProbeResult.lost());return;
                    }
                    boolean fallback=PaymentView.canCapture(channel,via,Build.VERSION.SDK_INT,
                        getSharedPreferences("test",MODE_PRIVATE).getBoolean("wxOcr",false));
                    if(root.isPassword() || window<0){show(ProbeResult.unsafe(channel));return;}
                    checkSafety=fallback;
                    imageBlocked=false;
                    boolean expanded=getSharedPreferences("test",MODE_PRIVATE).getBoolean("extended",false);
                    PaymentView page=new PaymentView(channel,expanded);
                    Rect frame=new Rect();
                    root.getBoundsInScreen(frame);
                    if(!collect(root,page,0,frame,null)){
                        show(ProbeResult.unsafe(channel));return;
                    }
                    if(elapsed()>3000){show(ProbeResult.lost());return;}
                    if(imageBlocked){show(ProbeResult.unsafe(channel));return;}
                    if(!page.seen() && !fallback && retry(page))return;
                    if(page.seen() || fallback || elapsed()>=2000) {
                        parse(channel,page);return;
                    }
                }
            }
        } catch(RuntimeException ignored) {
            if(elapsed()>=2000) {
                stop="E4";
                show(ProbeResult.failure("窗口读取异常",channel,"读取时窗口失效或系统返回异常。请保持页面静止再试。"));return;
            }
        } finally {if(root!=null)root.recycle();}
        if(elapsed()>=2000)show(ProbeResult.lost());
        else main.postDelayed(this::attempt,window<0?150:350);
    }
    private boolean sameWechatWindow(){
        if(live!=this || locked(this) || !getSharedPreferences("test",MODE_PRIVATE).getBoolean("wxOcr",false))return false;
        AccessibilityNodeInfo root=null;
        try{
            fresh();
            root=getRootInActiveWindow();
            return root!=null && !root.isPassword() && root.getWindowId()==window &&
                Payment.WX.contentEquals(String.valueOf(root.getPackageName()));
        }catch(RuntimeException e){return false;}
        finally{if(root!=null)root.recycle();}
    }
    private void captureWechat(){
        int token=generation;
        capturing=true;
        if(!sameWechatWindow()){stop="W0";show(ProbeResult.lost());return;}
        main.postDelayed(()->{
            if(token==generation && capturing){
                generation++;
                stop="O9";
                show(ProbeResult.failure("识别超时","微信 · 本机 OCR","未能及时完成，本次结果已丢弃。"));
            }
        },15000);
        WechatCapture.request(this,window,worker,()->token==generation,new WechatCapture.Callback(){
            @Override public boolean current(){
                return token==generation && capturing && sameWechatWindow();
            }
            @Override public void done(String code,ProbeResult value){
                if(token!=generation || !capturing)return;
                boolean valid=current();
                stop=valid?code:"W0";
                show(valid?value:ProbeResult.lost());
            }
        });
    }
    private boolean collect(AccessibilityNodeInfo node,PaymentView page,int depth,
                            Rect frame,PaymentView.Box bubble) {
        if(depth>45 || ++visited>480 || elapsed()>3000){stop="L1";return false;}
        if(node.isPassword()){stop="P1";return false;}
        if(node.getWindowId()!=window){stop="W1";return false;}
        if(checkSafety && node.isVisibleToUser() &&
            (PaymentView.sensitive(node.getContentDescription()) ||
                (!node.isEditable() && PaymentView.sensitive(node.getText()))))imageBlocked=true;
        if(node.isEditable()){
            skipped++;
            page.input();
            return page.extended;
        }
        if(node.isVisibleToUser()){
            visible++;
            PaymentView.Box pos=null;
            if(page.extended && frame.width()>0 && frame.height()>0){
                Rect r=new Rect();
                node.getBoundsInScreen(r);
                pos=new PaymentView.Box((r.left-frame.left)*1000/frame.width(),(r.top-frame.top)*1000/frame.height(),
                    (r.right-frame.left)*1000/frame.width(),(r.bottom-frame.top)*1000/frame.height());
                if(pos.bubble() && bubble==null)bubble=pos;
            }
            CharSequence label=node.getText();
            boolean description=label==null || label.toString().trim().isEmpty();
            CharSequence alt=node.getContentDescription();
            if(description)label=alt;
            if(label!=null && !label.toString().trim().isEmpty()){
                if(description)descriptions++;else labels++;
                page.accept(label.toString(),pos,bubble,description);
                if(!description && alt!=null && !label.toString().contentEquals(alt))
                    page.altAmount(alt.toString(),pos);
            }
        }
        for(int i=0;(checkSafety || !page.finished()) && i<node.getChildCount();i++){
            AccessibilityNodeInfo child=node.getChild(i);
            if(child==null){missing++;continue;}
            try{if(!collect(child,page,depth+1,frame,bubble))return false;}
            finally{child.recycle();}
        }
        return true;
    }
    private void parse(String channel,PaymentView page) {
        int token=generation;
        worker.execute(()->{
            ProbeResult result;
            try{result=page.result();}
            catch(RuntimeException e){result=ProbeResult.unsafe(channel);}
            ProbeResult value=result;
            main.post(()->{
                if(token!=generation || live!=this)return;
                AccessibilityNodeInfo root=null;
                try {
                    root=getRootInActiveWindow();
                    if(root==null || root.isPassword() || root.getWindowId()!=window ||
                       !channel.equals(ProbeResult.channel(String.valueOf(root.getPackageName()),Sample.visible))){
                        show(ProbeResult.lost());return;
                    }
                } catch(RuntimeException e){show(ProbeResult.lost());return;}
                finally{if(root!=null)root.recycle();}
                amountInfo=page.amountSummary();
                if(checkSafety && page.needsImage(value)){
                    captureWechat();return;
                }
                if(ProbeResult.AMOUNT.equals(value.status) && retry(page))return;
                show(value);
            });
        });
    }
    // Window-state events are filtered to the wallets. Check only the window id while
    // an amount is visible, so switching to another app also clears the overlay.
    boolean previewActive(){
        AccessibilityNodeInfo root=null;
        try{
            if(panel==null || live!=this || locked(this))return false;
            if(panel.editing())return walletBehindEditor();
            root=getRootInActiveWindow();
            return root!=null && !root.isPassword() && root.getWindowId()==window &&
                app.equals(ProbeResult.channel(String.valueOf(root.getPackageName()),Sample.visible));
        }catch(RuntimeException ignored){return false;}
        finally{if(root!=null)root.recycle();}
    }
    private void guardPanel(){
        if(!previewActive()){
            boolean editing=panel!=null && panel.editing();
            panelStatus(editing?"编辑窗口失效":"原窗口失效");
            clear();
            if(editing && !locked(this))toast(this,"无法确认原页面，编辑已取消，未保存");
            return;
        }
        main.postDelayed(this::guardPanel,450);
    }
    private void show(ProbeResult result) {
        if(locked(this) || live!=this){clear();return;}
        String diagnostic=summary(result);
        capturing=false;
        if(reports.size()>=5)reports.removeFirst();
        reports.addLast(diagnostic);
        extra(false);
        if(result.cents==0){
            String detail=result.detail;
            if(ProbeResult.EMPTY.equals(result.status)){
                detail=visited==1?"窗口只返回了根节点，未读到子控件。":
                    visible==0?"窗口中的控件均未标记为可见。":"已找到可见控件，但没有可用的文字或描述。";
            }
            if("L1".equals(stop))detail="页面结构过大或读取超时，已停止。";
            result=ProbeResult.failure(result.status,result.channel,detail+"\n"+diagnostic+"\n可在绿色测试图标内复制诊断。");
        }
        try{
            panel=new ResultPanel(this,result,via,elapsed(),this::clear);
            if(result.cents>0)main.postDelayed(this::guardPanel,450);
            main.postDelayed(expire,result.cents>0?45000:20000);
        }catch(RuntimeException e){
            clear();
            panelStatus("显示失败");
            toast(this,via+"已触发 · "+result.status+"，系统未显示结果浮窗");
        }
    }
}
