package io.github.ankissa.yueji.reviewtest;

import android.app.Activity;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import static io.github.ankissa.yueji.reviewtest.Ui.*;

public final class Home extends Activity {
    private Store store;
    private LinearLayout page;
    private TextView clock;
    private int delay = 5;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable refresh = this::render;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = new Store(this);
        if (state != null) delay = state.getInt("delay",5);
        getWindow().setStatusBarColor(BG);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        if (Build.VERSION.SDK_INT >= 35) scroll.setOnApplyWindowInsetsListener((v,insets)->{
            android.graphics.Insets p = insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(p.left,p.top,p.right,p.bottom);
            return insets;
        });
        page = column(this,16);
        scroll.addView(page);
        setContentView(scroll);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt("delay",delay);
        super.onSaveInstanceState(state);
    }

    @Override protected void onResume() {
        super.onResume();
        render();
    }

    @Override protected void onPause() {
        main.removeCallbacks(refresh);
        super.onPause();
    }

    private void permission() {
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:"+getPackageName())));
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(this,"请在系统设置搜索「悬浮窗」，允许月记·弹窗测试",Toast.LENGTH_LONG).show();
        }
    }

    private void start(long existing, int seconds) {
        Trial t = store.read();
        if (existing != t.id || ReviewService.running(t.id)) return;
        if (existing == 0) t = store.prepare();
        ReviewService.launch(this,t.id,seconds);
        render();
    }

    private void render() {
        main.removeCallbacks(refresh);
        Trial t = store.read();
        boolean running = ReviewService.running(t.id);
        if (running && clock != null) {
            countdown();
            return;
        }
        page.removeAllViews();
        clock = null;
        label(page,"月记  /  独立测试版    0.1.0",13,GREEN,true,4);
        label(page,"支付后弹窗测试",25,INK,true,4);
        hint(page,"只用模拟账单，不读取支付通知，不影响正式账本。");
        boolean granted = Settings.canDrawOverlays(this);
        LinearLayout box = card(page,16);
        if (t.id == 0) {
            label(box,"模拟一笔付款",19,INK,true,0);
            hint(box,"校园食堂  ·  "+Trial.AMOUNT+"  ·  餐饮");
            hint(box,"启动后切到微信、支付宝或桌面，等待小窗出现。无需实际付款。");
            LinearLayout row = new LinearLayout(this);
            add(box,row,10);
            for (int d : new int[]{5,10,20}) {
                Button b = button(row,d+" 秒",delay==d,()->{ delay=d; render(); });
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0,-2,1);
                if (d>5) p.leftMargin=dp(this,6);
                b.setLayoutParams(p);
            }
            button(box,"开始延时测试",true,()->start(0,delay));
        } else {
            label(box,running?"模拟测试中":"待确认  ·  1 笔",15,GREEN,true,0);
            sample(box,t.id);
            if (running) {
                clock = label(box,"",16,GREEN,true,10);
                hint(box,"现在可切到其他应用。小窗未显示时，仍可在这里处理。");
                button(box,"停止测试，保留待确认",false,()->{
                    stopService(new Intent(this,ReviewService.class));
                    main.postDelayed(refresh,250);
                });
                countdown();
            } else {
                hint(box,"未计入测试账本，可重新弹出同一笔。");
                button(box,"重新弹出这笔",true,()->start(t.id,0));
                button(box,"在这里确认记账",false,()->{ store.confirm(this,t.id); render(); });
            }
        }
        LinearLayout grant = card(page,12);
        label(grant,granted?"悬浮窗权限已开启":"悬浮窗权限未开启",17,granted?GREEN:WARN,true,0);
        hint(grant,granted?"部分支付页面会隐藏小窗，可切回桌面对照。":
                "请在系统列表找到「月记·弹窗测试」并允许显示在其他应用上层。未授权也可测试待确认。");
        button(grant,granted?"管理悬浮窗权限":"去授权",false,this::permission);
        LinearLayout log = card(page,12);
        label(log,"测试账本  ·  已确认 "+t.count+" 笔",17,INK,true,0);
        hint(log,t.message);
        if (t.count > 0) {
            label(log,"模拟支出合计  "+t.total(),16,GREEN,true,14);
            if (t.count > 3) hint(log,"最近 3 笔");
            for (int i=t.count; i>Math.max(0,t.count-3); i--) hint(log,store.entry(i));
        }
    }

    private void countdown() {
        int seconds = ReviewService.seconds();
        clock.setText(seconds>0 ? seconds+" 秒后尝试弹窗" : "正在测试小窗显示");
        main.postDelayed(refresh,300);
    }
}
