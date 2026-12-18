package io.github.ankissa.yueji;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import static io.github.ankissa.yueji.Ui.*;

public final class Sample extends Activity {
    static boolean visible;
    @Override protected void onStart(){super.onStart();visible=true;}
    @Override protected void onStop(){visible=false;super.onStop();}
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        LinearLayout page=page(this);
        text(page,ProbeResult.SAMPLE,16,GREEN,true,12).setGravity(Gravity.CENTER);
        LinearLayout receipt=card(page);
        text(receipt,"支付成功",20,INK,true,14).setGravity(Gravity.CENTER);
        text(receipt,"¥16.80",36,GREEN,true,10).setGravity(Gravity.CENTER);
        TextView merchant=text(receipt,"商户：瑞幸咖啡",17,INK,true,24);
        note(receipt,"付款方式：模拟钱包");
        LinearLayout help=card(page);
        heading(help,"保持此页打开");
        note(help,"下拉控制中心，点「月记识别」。也可使用已配置的手势或无障碍按钮。");
        note(help,"下方按钮可单独验证页面读取，帮助判断快捷入口是否正常。");
        button(help,"直接测试页面读取",true,()->ProbeService.trigger(this,"模拟页按钮"));
        button(help,"切换模拟商户",false,()->{
            boolean coffee=merchant.getText().toString().equals("商户：瑞幸咖啡");
            merchant.setText(coffee?"商户：校园超市":"商户：瑞幸咖啡");
            merchant.announceForAccessibility(merchant.getText());
        });
        button(help,"返回测试设置",false,this::finish);
        note(page,"本页仅为演示，没有发生真实交易。");
    }
}
