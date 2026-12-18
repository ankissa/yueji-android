package io.github.ankissa.yueji;

import android.app.*;
import android.content.*;
import android.graphics.drawable.Icon;
import android.os.*;
import android.provider.Settings;
import android.widget.*;
import io.github.ankissa.yueji.quicktest.R;
import static io.github.ankissa.yueji.Ui.*;

public final class Guide extends Activity {
    private TextView connection,access,gesture,diagnostics;
    private Button arm;
    private final Handler timer=new Handler(Looper.getMainLooper());
    private final Runnable poll=new Runnable(){
        public void run(){update();timer.postDelayed(this,1200);}
    };
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        LinearLayout page=page(this);
        text(page,"月记    /    04     快捷测试",14,GREEN,true,6);
        text(page,"快捷记一笔",27,INK,true,4);
        note(page,"先核对，再确认。只保存到本机测试账本，与正式版隔离。");
        button(page,"查看测试账本",true,()->startActivity(new Intent(this,TestBook.class)));
        button(page,"打开模拟付款页",false,()->startActivity(new Intent(this,Sample.class)));
        SharedPreferences prefs=getSharedPreferences("test",MODE_PRIVATE);
        LinearLayout ocr=card(page);
        heading(ocr,"微信 · 本机 OCR");
        note(ocr,"打开微信转账、红包或单笔账单详情，从底部双指上滑或点控制中心「月记识别」。在聊天页请完整显示右侧卡片，收款后核对「收入 · 已收款」。");
        note(ocr,"补记旧转账时，先保存聊天卡片，10 分钟内再识别详情，匹配后直接显示「更新原记录时间？」。红包请在浮窗选收入或支出后确认。");
        String disclosure=Build.VERSION.SDK_INT>=34?"文字不足时截取一次当前微信窗口，可能包含聊天和交易信息。":
            "文字不足时截取一次当前屏幕，可能包含聊天、通知及其他应用的浮窗。请全屏使用。";
        Switch capture=new Switch(this);
        capture.setText("允许微信单次截屏识别");
        capture.setTextSize(16);capture.setTextColor(GREEN);
        capture.setMinimumHeight(dp(this,48));
        capture.setEnabled(Build.VERSION.SDK_INT>=30);
        capture.setChecked(capture.isEnabled() && prefs.getBoolean("wxOcr",false));
        capture.setOnClickListener(v->{
            if(!capture.isChecked()){prefs.edit().putBoolean("wxOcr",false).apply();return;}
            capture.setChecked(false);
            new AlertDialog.Builder(this).setTitle("启用微信本机 OCR？")
                .setMessage(disclosure+"仅在微信前台主动触发。请避开密码、验证码及付款码。图片只在内存中处理，不存相册，不上传。可随时关闭。")
                .setNegativeButton("取消",null)
                .setPositiveButton("同意并开启",(d,i)->{
                    prefs.edit().putBoolean("wxOcr",true).apply();
                    capture.setChecked(true);
                }).show();
        });
        append(ocr,capture,6);
        note(ocr,capture.isEnabled()?disclosure+"本机处理，不保存图片。黄色图标不触发截屏。":"本机系统低于 Android 11，仅支持文字识别。");
        LinearLayout extra=card(page);
        heading(extra,"扩展识别 · 无障碍文字");
        note(extra,"建议开启此项。支付宝账单只读文字。微信优先读文字，必要时再使用单独授权的本机 OCR。");
        note(extra,"仅在触发时检查当前可见文字和位置，可能接触聊天内容。跳过输入框，不保存原文。");
        Switch toggle=new Switch(this);
        toggle.setText("允许扩展识别");
        toggle.setTextColor(GREEN);
        toggle.setTextSize(16);
        toggle.setMinimumHeight(dp(this,48));
        toggle.setChecked(prefs.getBoolean("extended",false));
        toggle.setOnCheckedChangeListener((v,on)->prefs.edit().putBoolean("extended",on).apply());
        append(extra,toggle,6);
        LinearLayout feedback=card(page);
        heading(feedback,"本次诊断");
        note(feedback,"最近 5 次触发，仅在内存中保留状态和计数。可复制给开发者，不含交易内容。");
        diagnostics=note(feedback,"");
        diagnostics.setTextIsSelectable(true);
        button(feedback,"复制诊断",false,()->{
            String report=ProbeService.report();
            if(report.isEmpty()){ProbeService.toast(this,"还没有可复制的诊断");return;}
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("月记诊断","QuickTest 0.5.0\n"+report));
            ProbeService.toast(this,"已复制诊断");
        });
        button(feedback,"清空诊断",false,()->{ProbeService.forget();update();});
        LinearLayout service=card(page);
        heading(service,"1   连接无障碍服务");
        connection=text(service,"",16,GREEN,true,8);
        note(service,"选择「月记·快捷测试」。无需开启正式版月记，也无需通知使用权。");
        button(service,"打开无障碍设置",false,this::authorize);

        LinearLayout tile=card(page);
        heading(tile,"2   选择触发方式");
        note(tile,"iQOO Neo10  ·  在本服务快捷方式中勾选「无障碍功能启动手势」，从屏幕底部双指上滑，无需临时开启黄色图标。");
        note(tile,"下拉控制中心，进入编辑，把「月记识别」拖到常用区域。");
        if(Build.VERSION.SDK_INT>=33)button(tile,"请求添加「月记识别」",false,this::addTile);
        access=note(tile,"");

        LinearLayout test=card(page);
        heading(test,"3   试一次付款");
        note(test,"打开模拟页，点控制中心的「月记识别」或无障碍按钮。应显示 ¥16.80 和瑞幸咖啡。");
        note(test,"浮窗里左右滑动可选分类，点「编辑这笔」可自定义。确认保存后，同渠道、同收支的同一消费商户会沿用上次手选分类。");
        note(test,"用模拟付款页试试。第一次改分类并保存，再识别一次，看是否显示「上次手选」。点「切换模拟商户」可测试另一家店的同额付款。");

        LinearLayout tap=card(page);
        heading(tap,"可选   双击背部");
        note(tap,"Redmi K80  ·  在设置中搜索「背部轻敲」「背部轻点」或「快捷手势」。");
        note(tap,"若能指定应用，选择黄色图标「月记·识别」，再临时开启下方入口。没有此选项就用控制中心。");
        gesture=note(tap,"");
        arm=button(tap,"临时开启手势入口",false,this::toggleArm);
        note(page,"确认后记录保留在本机，可在测试账本中删除。真机反馈只需说明机型、入口、是否正确和失败提示，无需提供交易截图。");
        text(page,"QuickTest   0.5.0    ·    Android "+Build.VERSION.RELEASE+"    ·    "+Build.MODEL,12,MUTED,false,14);
    }
    @Override protected void onResume(){super.onResume();poll.run();}
    @Override protected void onPause(){timer.removeCallbacks(poll);super.onPause();}
    private void update(){
        String report=ProbeService.report();
        String display=report.isEmpty()?"暂无诊断":report;
        if(!display.contentEquals(diagnostics.getText()))diagnostics.setText(display);
        ProbeService s=ProbeService.live;
        connection.setTextColor(s==null?WARN:GREEN);
        connection.setText(s!=null?"已连接，可以测试":ProbeService.granted(this)?
            "已授权，服务未连接。请检查后台限制。":"尚未开启");
        access.setText(s!=null && s.buttonAvailable()?"无障碍按钮可用，可在系统中选择本测试服务。":
            "备用入口：若系统支持，可在无障碍设置中为测试服务分配快捷按钮。");
        boolean armed=s!=null && s.armed();
        gesture.setText(armed?"已临时开启，10 分钟后或服务断开时自动关闭。":
            "默认关闭。临时开启期间，其他应用也可能唤起此入口，仍须本人确认才能保存。");
        arm.setText(armed?"关闭手势入口":"临时开启 10 分钟");
    }
    private void toggleArm(){
        ProbeService s=ProbeService.live;
        if(s==null){ProbeService.toast(this,"请先连接无障碍服务");return;}
        s.arm(!s.armed());update();
    }
    private void authorize(){
        new AlertDialog.Builder(this).setTitle("允许读取付款页？")
            .setMessage("无障碍服务具备读取屏幕和截屏的能力。只在主动触发后识别微信、支付宝或模拟页。微信截屏需另行开启，可能包含聊天及交易内容。不操作付款、不保存图片或原文、不联网。可随时在系统中关闭。")
            .setNegativeButton("取消",null)
            .setPositiveButton("前往设置",(d,i)->{
                try{startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));}
                catch(RuntimeException e){ProbeService.toast(this,"请手动打开系统无障碍设置");}
            }).show();
    }
    private void addTile(){
        try{
            getSystemService(StatusBarManager.class).requestAddTileService(new ComponentName(this,ProbeTile.class),
                "月记识别",Icon.createWithResource(this,R.drawable.tile),getMainExecutor(),r->{
                    boolean ok=r==StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ||
                        r==StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED;
                    ProbeService.toast(this,ok?"控制中心已添加「月记识别」":"可在控制中心的编辑页手动添加");
                });
        }catch(RuntimeException e){ProbeService.toast(this,"请在控制中心手动添加「月记识别」");}
    }
}
