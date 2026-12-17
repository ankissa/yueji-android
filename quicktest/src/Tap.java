package io.github.ankissa.yueji;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/** Separate launcher target for ROMs that map a gesture to an app. Never return data to callers. */
public final class Tap extends Activity {
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        finish();
        if(state!=null || !Intent.ACTION_MAIN.equals(getIntent().getAction()) ||
           (getIntent().getFlags()&Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)!=0)return;
        if(ProbeService.live!=null && !ProbeService.live.armed()){
            ProbeService.toast(this,"请在「月记·快捷测试」中临时开启手势入口");
            return;
        }
        ProbeService.trigger(this,"手势入口");
    }
}
