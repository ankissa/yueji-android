package io.github.ankissa.yueji;

import android.accessibilityservice.AccessibilityButtonController;
import android.accessibilityservice.AccessibilityService;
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
    private int generation,window;
    private ResultPanel panel;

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
    @Override public void onDestroy(){disconnect();worker.shutdownNow();super.onDestroy();}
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
        main.removeCallbacksAndMessages(null);
        if(panel!=null){panel.close();panel=null;}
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
        clear();
        this.via=via;
        started=SystemClock.elapsedRealtime();
        window=-1;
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
            root=getRootInActiveWindow();
            if(root!=null) {
                channel=ProbeResult.channel(String.valueOf(root.getPackageName()),Sample.visible);
                if(window!=-1 && window!=root.getWindowId()){
                    show(ProbeResult.lost());return;
                }
                if(!channel.isEmpty()){
                    window=root.getWindowId();
                    boolean expanded=getSharedPreferences("test",MODE_PRIVATE).getBoolean("extended",false);
                    PaymentView page=new PaymentView(channel,expanded);
                    Rect frame=new Rect();
                    root.getBoundsInScreen(frame);
                    if(!collect(root,page,new int[]{260},0,frame,null)){
                        show(ProbeResult.unsafe(channel));return;
                    }
                    if(elapsed()>3000){show(ProbeResult.lost());return;}
                    if(page.seen() || elapsed()>=2000) {
                        parse(channel,page);return;
                    }
                }
            }
        } catch(RuntimeException ignored) {
            if(elapsed()>=2000) {
                show(ProbeResult.failure(ProbeResult.EMPTY,channel,"系统拒绝读取或窗口已失效，请重新触发。"));return;
            }
        } finally {if(root!=null)root.recycle();}
        if(elapsed()>=2000)show(ProbeResult.lost());
        else main.postDelayed(this::attempt,150);
    }
    private boolean collect(AccessibilityNodeInfo node,PaymentView page,int[] left,int depth,
                            Rect frame,PaymentView.Box bubble) {
        if(depth>30 || --left[0]<0 || node.isPassword() || elapsed()>3000)return false;
        if(node.getWindowId()!=window)return false;
        if(node.isEditable()){
            page.input();
            return page.extended;
        }
        if(node.isVisibleToUser()){
            PaymentView.Box pos=null;
            if(page.extended && frame.width()>0 && frame.height()>0){
                Rect r=new Rect();
                node.getBoundsInScreen(r);
                pos=new PaymentView.Box((r.left-frame.left)*1000/frame.width(),(r.top-frame.top)*1000/frame.height(),
                    (r.right-frame.left)*1000/frame.width(),(r.bottom-frame.top)*1000/frame.height());
                if(pos.bubble() && bubble==null)bubble=pos;
            }
            CharSequence label=node.getText();
            boolean description=label==null || label.length()==0;
            if(description)label=node.getContentDescription();
            if(label!=null && label.length()>0)page.accept(label.toString(),pos,bubble,description);
        }
        for(int i=0;!page.finished() && i<node.getChildCount();i++){
            AccessibilityNodeInfo child=node.getChild(i);
            if(child==null)continue;
            try{if(!collect(child,page,left,depth+1,frame,bubble))return false;}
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
                    if(root==null || root.getWindowId()!=window ||
                       !channel.equals(ProbeResult.channel(String.valueOf(root.getPackageName()),Sample.visible))){
                        show(ProbeResult.lost());return;
                    }
                } catch(RuntimeException e){show(ProbeResult.lost());return;}
                finally{if(root!=null)root.recycle();}
                show(value);
            });
        });
    }
    // Window-state events are filtered to the wallets. Check only the window id while
    // an amount is visible, so switching to another app also clears the overlay.
    private void guardPanel(){
        if(panel==null)return;
        AccessibilityNodeInfo root=null;
        try{
            root=getRootInActiveWindow();
            if(locked(this) || root==null || root.getWindowId()!=window){clear();return;}
            main.postDelayed(this::guardPanel,450);
        }catch(RuntimeException ignored){clear();}
        finally{if(root!=null)root.recycle();}
    }
    private void show(ProbeResult result) {
        if(locked(this) || live!=this){clear();return;}
        try{
            panel=new ResultPanel(this,result,via,elapsed(),this::clear);
            if(result.cents>0)main.postDelayed(this::guardPanel,450);
            main.postDelayed(this::clear,20000);
        }catch(RuntimeException e){
            clear();
            toast(this,via+"已触发 · "+result.status+"，系统未显示结果浮窗");
        }
    }
}
