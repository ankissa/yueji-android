package io.github.ankissa.yueji;

import android.content.Context;
import android.graphics.PixelFormat;
import android.view.*;
import android.widget.*;
import static io.github.ankissa.yueji.Ui.*;

final class ResultPanel {
    private final WindowManager wm;
    private final ScrollView scroll;

    ResultPanel(Context context,ProbeResult result,String via,long ms,Runnable close){
        Context c=new ContextThemeWrapper(context,android.R.style.Theme_Material_Light_NoActionBar);
        wm=context.getSystemService(WindowManager.class);
        scroll=new ScrollView(c);
        scroll.setBackground(rounded(c,WHITE,22));
        LinearLayout box=column(c,22);
        scroll.addView(box);
        text(box,"月记  ·  "+via+"已触发    "+ms+" ms",13,GREEN,true,0);
        note(box,"无障碍已连接"+(result.channel.isEmpty()?"":"   /   "+result.channel));
        text(box,result.status,21,result.cents>0?INK:WARN,true,12);
        if(result.cents>0){
            text(box,result.amount(),32,GREEN,true,6);
            if(!result.merchant.isEmpty())text(box,"交易对象   "+result.merchant,16,INK,true,5);
            else if(ProbeResult.OK.equals(result.status))note(box,"商户未识别");
        }
        note(box,result.detail);
        button(box,"关闭",true,close);
        int width=Math.min(dp(c,368),c.getResources().getDisplayMetrics().widthPixels-dp(c,32));
        WindowManager.LayoutParams lp=new WindowManager.LayoutParams(width,-2,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_SECURE,
            PixelFormat.TRANSLUCENT);
        lp.gravity=Gravity.CENTER;
        wm.addView(scroll,lp);
    }
    void close(){
        try{wm.removeViewImmediate(scroll);}catch(IllegalArgumentException ignored){}
    }
}
