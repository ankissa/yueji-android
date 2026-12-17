package io.github.ankissa.yueji;

import android.accessibilityservice.AccessibilityButtonController;
import android.accessibilityservice.AccessibilityService;
import android.app.KeyguardManager;
import android.content.*;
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
                trigger(ProbeService.this,"无障碍按钮");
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
        if(locked(c)){toast(c,"请解锁后在付款成功页重新触发");return;}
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
                    StringBuilder text=new StringBuilder();
                    if(!collect(root,text,new int[]{160},0)){
                        show(ProbeResult.unsafe(channel));return;
                    }
                    if(elapsed()>3000){show(ProbeResult.lost());return;}
                    if(text.length()>0 || elapsed()>=2000) {
                        parse(channel,text.toString());return;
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
    private boolean collect(AccessibilityNodeInfo node,StringBuilder text,int[] left,int depth) {
        if(depth>22 || --left[0]<0 || node.isPassword() || node.isEditable() || elapsed()>3000)return false;
        if(node.getWindowId()!=window)return false;
        if(node.isVisibleToUser()){
            CharSequence label=node.getText();
            if(label==null || label.length()==0) label=node.getContentDescription();
            if(label!=null && label.length()>0){
                if(label.length()>350 || text.length()+label.length()>1799)return false;
                String line=label.toString().trim();
                if(!line.isEmpty()){
                    text.append(line).append('\n');
                    if(!ProbeResult.plausibleStart(text.toString()))left[0]=-1;
                }
            }
        }
        for(int i=0;left[0]>=0 && i<node.getChildCount();i++){
            AccessibilityNodeInfo child=node.getChild(i);
            if(child==null)continue;
            try{if(!collect(child,text,left,depth+1))return false;}
            finally{child.recycle();}
        }
        return true;
    }
    private void parse(String channel,String text) {
        int token=generation;
        worker.execute(()->{
            ProbeResult result;
            try{result=ProbeResult.parse(channel,text);}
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
