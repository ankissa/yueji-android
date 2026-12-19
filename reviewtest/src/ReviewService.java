package io.github.ankissa.yueji.reviewtest;

import android.app.*;
import android.content.*;
import android.graphics.PixelFormat;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import static io.github.ankissa.yueji.reviewtest.Ui.*;

/** A short, user-started experiment. Never starts an Activity from the background. */
public final class ReviewService extends Service {
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static long activeId, due;
    private long id, expires;
    private Store store;
    private WindowManager windows;
    private ScrollView panel;
    private TextView remaining;
    private final BroadcastReceiver screen = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent intent) {
            if (panel != null) finish("屏幕已关闭，小窗已收起");
        }
    };

    static boolean running(long target) {
        return target != 0 && activeId == target;
    }

    static int seconds() {
        return (int)Math.max(0, (due-SystemClock.elapsedRealtime()+999)/1000);
    }

    static void launch(Activity a, long target, int delay) {
        activeId = target;
        due = SystemClock.elapsedRealtime() + delay*1000L;
        try {
            a.startService(new Intent(a, ReviewService.class).putExtra("id",target));
        } catch (RuntimeException unavailable) {
            activeId = 0;
            new Store(a).update(target,false,"系统未允许启动，请回到应用重试");
        }
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        windows = getSystemService(WindowManager.class);
        store = new Store(this);
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(screen,filter,RECEIVER_NOT_EXPORTED);
        else registerReceiver(screen,filter);
    }

    @Override public int onStartCommand(Intent i, int flags, int startId) {
        long target = i == null ? 0 : i.getLongExtra("id",0);
        if (running(target) && store.read().id == target) {
            hide();
            id = target;
            main.postDelayed(show, Math.max(0,due-SystemClock.elapsedRealtime()));
        } else if (id == 0) stopSelf();
        return START_NOT_STICKY;
    }

    private String blocked() {
        return Trial.blocked(getSystemService(PowerManager.class).isInteractive()
                && !getSystemService(KeyguardManager.class).isKeyguardLocked(),
                Settings.canDrawOverlays(this));
    }

    private final Runnable show = () -> {
        if (store.read().id != id) { finish(null); return; }
        String reason = blocked();
        if (reason != null) { finish(reason); return; }
        try {
            Context c = new ContextThemeWrapper(this, android.R.style.Theme_Material_Light_NoActionBar);
            ScrollView v = new ScrollView(c);
            v.setBackground(shape(c,WHITE,22));
            LinearLayout box = column(c,20);
            v.addView(box);
            label(box,"月记  /  弹窗测试      ·      模拟账单",14,GREEN,true,0);
            sample(box,id);
            label(box,"餐饮   ·   仅写入测试账本",14,DIM,false,12);
            button(box,"确认记账",true,this::confirm);
            button(box,"稍后处理",false,()->finish("已选择稍后处理"));
            remaining = hint(box,"");
            remaining.setGravity(Gravity.CENTER);
            int width = Math.min(dp(c,368), c.getResources().getDisplayMetrics().widthPixels-dp(c,32));
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(width,-2,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_SECURE,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.CENTER;
            lp.setTitle("YuejiReviewSample");
            windows.addView(v,lp);
            panel = v;
            store.update(id,false,"已请求显示，实际可见性请在屏幕上核对");
            expires = SystemClock.elapsedRealtime() + Trial.TIMEOUT*1000L;
            tick();
        } catch (RuntimeException e) {
            finish("小窗显示失败，已保留待确认");
        }
    };

    private void tick() {
        String reason = blocked();
        if (reason != null) { finish(reason); return; }
        long left = expires-SystemClock.elapsedRealtime();
        if (left <= 0) { finish("等待超时，已保留待确认"); return; }
        remaining.setText((left+999)/1000 + " 秒后收起，未确认不入账");
        main.postDelayed(check,Math.min(400,left));
    }

    private final Runnable check = this::tick;

    private void confirm() {
        String reason = blocked();
        if (reason != null) { finish(reason); return; }
        if (panel == null || SystemClock.elapsedRealtime() >= expires) {
            finish("等待超时，已保留待确认");
            return;
        }
        store.confirm(this,id);
        finish(null);
    }

    private void hide() {
        main.removeCallbacks(show);
        main.removeCallbacks(check);
        if (panel != null) {
            try { windows.removeViewImmediate(panel); }
            catch (IllegalArgumentException alreadyRemoved) { /* Permission was revoked. */ }
            panel = null;
        }
    }

    private void finish(String status) {
        hide();
        if (status != null) store.update(id,false,status);
        if (activeId == id) activeId = 0;
        id = 0;
        stopSelf();
    }

    @Override public void onDestroy() {
        hide();
        unregisterReceiver(screen);
        if (id != 0 && id == activeId) {
            activeId = 0;
            store.update(id,false,"测试已停止，已保留待确认");
        }
        super.onDestroy();
    }
}
