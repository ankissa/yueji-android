package io.github.ankissa.yueji;

import android.content.Context;
import android.graphics.PixelFormat;
import android.view.*;
import android.widget.*;
import java.time.LocalDateTime;
import static io.github.ankissa.yueji.Ui.*;

/** Non-focusable preview keeps the wallet in front. Only an explicit tap opens the editor. */
final class ResultPanel {
    private final WindowManager wm;
    private final ScrollView scroll;
    private boolean closed;

    ResultPanel(ProbeService service,ProbeResult result,String via,long ms,Runnable close){
        Context c=new ContextThemeWrapper(service,android.R.style.Theme_Material_Light_NoActionBar);
        wm=service.getSystemService(WindowManager.class);
        scroll=new ScrollView(c);
        scroll.setBackground(rounded(c,WHITE,22));
        scroll.setFilterTouchesWhenObscured(true);
        LinearLayout box=column(c,20);
        scroll.addView(box);
        boolean ok=result.cents>0;
        text(box,"月记  /  测试账本     "+via+" · "+ms+" ms",13,GREEN,true,0);
        note(box,result.channel+(ok && !result.channel.contains("OCR")?" · 文字识别":""));
        text(box,result.status,19,ok?INK:WARN,true,10);
        if(ok)text(box,result.amount(),32,GREEN,true,4);
        if(!ok || result.kind==ProbeResult.Kind.PENDING){
            note(box,ok?"对方还没收款，请等交易完成再记账。":result.detail);
            button(box,"关闭",true,close);
        }else{
            Draft d=new Draft(result,LocalDateTime.now());
            text(box,(d.direction.isEmpty()?"收支待选":d.direction)+"  ·  "+d.category+
                (d.note.isEmpty()?"":"  ·  "+d.note),16,INK,true,5);
            note(box,d.when);
            if(d.chatEstimate())text(box,"暂用当前时间。保存后 10 分钟内再识别详情，可更新原时间。",14,WARN,false,3);
            else if(d.approximate)text(box,"未读到完整时间，已填当前时间。补记请修改。",14,WARN,false,3);
            if(result.detail.contains("聊天") || result.detail.contains("右侧"))
                note(box,"取当前可见的右侧卡片，请核对是否为目标交易。");
            if(d.direction.isEmpty())note(box,"请先选择收入或支出，再确认保存。");
            if(d.valid())button(box,"确认记入测试账本",true,()->{
                if(closed || !service.previewActive())return;
                try(TestLedger db=new TestLedger(c)){
                    TestLedger.Result state=db.save(d,false);
                    if(state==TestLedger.Result.SIMILAR){
                        edit(service,d,true,close);
                        return;
                    }
                    close.run();
                    ProbeService.toast(c,state==TestLedger.Result.SAVED?"已记入测试账本":"本次已保存");
                }catch(RuntimeException e){ProbeService.toast(c,"未能保存，请重试");}
            });
            button(box,d.direction.isEmpty()?"选择收支并编辑":"编辑这笔",!d.valid(),()->edit(service,d,false,close));
            button(box,"取消",false,close);
        }
        int width=Math.min(dp(c,368),c.getResources().getDisplayMetrics().widthPixels-dp(c,32));
        WindowManager.LayoutParams lp=new WindowManager.LayoutParams(width,-2,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_SECURE,
            PixelFormat.TRANSLUCENT);
        lp.gravity=Gravity.CENTER;
        wm.addView(scroll,lp);
    }
    private void edit(ProbeService service,Draft draft,boolean similar,Runnable close){
        if(closed || !service.previewActive())return;
        close.run();
        DraftEditor.open(service,draft,similar);
    }
    void close(){
        closed=true;
        try{wm.removeViewImmediate(scroll);}catch(IllegalArgumentException ignored){}
    }
}
