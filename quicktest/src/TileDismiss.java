package io.github.ankissa.yueji;

import android.app.Activity;
import android.os.Bundle;

public final class TileDismiss extends Activity {
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        finish();
        if(state==null)ProbeService.trigger(this,"控制中心");
    }
}
