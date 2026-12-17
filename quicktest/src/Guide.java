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
    private TextView connection,access,gesture;
    private Button arm;
    private final Handler timer=new Handler(Looper.getMainLooper());
    private final Runnable poll=new Runnable(){
        public void run(){update();timer.postDelayed(this,1200);}
    };
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        LinearLayout page=page(this);
        text(page,"月记    /    01     快捷测试",14,GREEN,true,6);
        text(page,"试读付款结果",27,INK,true,4);
        note(page,"只显示本次结果，不写账本。建议先用模拟页。");
        LinearLayout service=card(page);
        heading(service,"1   连接无障碍服务");
        connection=text(service,"",16,GREEN,true,8);
        note(service,"选择「月记·快捷测试」。无需开启正式版月记，也无需通知使用权。");
        button(service,"打开无障碍设置",false,this::authorize);

        LinearLayout tile=card(page);
        heading(tile,"2   添加控制中心开关");
        note(tile,"下拉控制中心，进入编辑，把「月记识别」拖到常用区域。");
        if(Build.VERSION.SDK_INT>=33)button(tile,"请求添加「月记识别」",false,this::addTile);
        access=note(tile,"");

        LinearLayout test=card(page);
        heading(test,"3   试一次付款");
        note(test,"打开模拟页，点控制中心的「月记识别」或无障碍按钮。应显示 ¥16.80 和瑞幸咖啡。");
        button(test,"打开模拟付款页",true,()->startActivity(new Intent(this,Sample.class)));

        LinearLayout tap=card(page);
        heading(tap,"可选   双击背部");
        note(tap,"Redmi K80  ·  在设置中搜索「背部轻敲」「背部轻点」或「快捷手势」。");
        note(tap,"iQOO Neo10  ·  在「快捷与辅助」中查找能在亮屏时启动应用的手势或按键。");
        note(tap,"若能指定应用，选择黄色图标「月记·识别」，再临时开启下方入口。没有此选项就用控制中心。");
        gesture=note(tap,"");
        arm=button(tap,"临时开启手势入口",false,this::toggleArm);
        note(page,"识别结果仅在本机短暂显示。真机反馈只需说明机型、入口、是否正确和失败提示，无需提供交易截图。");
        text(page,"QuickTest   0.1.0    ·    Android "+Build.VERSION.RELEASE+"    ·    "+Build.MODEL,12,MUTED,false,14);
    }
    @Override protected void onResume(){super.onResume();poll.run();}
    @Override protected void onPause(){timer.removeCallbacks(poll);super.onPause();}
    private void update(){
        ProbeService s=ProbeService.live;
        connection.setTextColor(s==null?WARN:GREEN);
        connection.setText(s!=null?"已连接，可以测试":ProbeService.granted(this)?
            "已授权，服务未连接。请检查后台限制。":"尚未开启");
        access.setText(s!=null && s.buttonAvailable()?"无障碍按钮可用，可在系统中选择本测试服务。":
            "备用入口：若系统支持，可在无障碍设置中为测试服务分配快捷按钮。");
        boolean armed=s!=null && s.armed();
        gesture.setText(armed?"已临时开启，10 分钟后或服务断开时自动关闭。":
            "默认关闭。临时开启期间，其他应用也可能唤起此入口，结果只在屏幕上显示。");
        arm.setText(armed?"关闭手势入口":"临时开启 10 分钟");
    }
    private void toggleArm(){
        ProbeService s=ProbeService.live;
        if(s==null){ProbeService.toast(this,"请先连接无障碍服务");return;}
        s.arm(!s.armed());update();
    }
    private void authorize(){
        new AlertDialog.Builder(this).setTitle("允许读取付款页？")
            .setMessage("无障碍服务具备读取屏幕的能力。测试包只在触发后尝试读取微信、支付宝或模拟页的可见内容。不会截图、点击付款、保存原文或联网。可随时在系统中关闭。")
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
