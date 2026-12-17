package io.github.ankissa.yueji;

import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.TileService;

public final class ProbeTile extends TileService {
    @Override public void onClick(){
        if(ProbeService.locked(this)){
            ProbeService.toast(this,"请解锁后再测试");return;
        }
        if(Build.VERSION.SDK_INT<31 || ProbeService.live==null){
            // Collapse the shade without opening the guide over the payment window.
            Intent intent=new Intent(this,TileDismiss.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try{
                if(Build.VERSION.SDK_INT>=34)
                    startActivityAndCollapse(android.app.PendingIntent.getActivity(this,0,intent,android.app.PendingIntent.FLAG_IMMUTABLE));
                else startActivityAndCollapse(intent);
                return;
            }catch(RuntimeException ignored){}
        }
        ProbeService.trigger(this,"控制中心");
    }
}
