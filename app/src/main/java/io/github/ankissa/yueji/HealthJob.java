package io.github.ankissa.yueji;

import android.app.job.*;
import android.content.*;

public final class HealthJob extends JobService {
    private static final int ID=170;
    static boolean update(Context app,boolean active){
        try{
            JobScheduler jobs=app.getSystemService(JobScheduler.class);
            if(!active){jobs.cancel(ID);return false;}
            if(jobs.getPendingJob(ID)!=null)return true;
            JobInfo job=new JobInfo.Builder(ID,new ComponentName(app,HealthJob.class))
                    .setPeriodic(6*60*60*1000L).setPersisted(true).build();
            return jobs.schedule(job)==JobScheduler.RESULT_SUCCESS;
        }catch(RuntimeException e){return false;}
    }
    @Override public boolean onStartJob(JobParameters params){
        LedgerStore.get(this).checkHealth();
        return false;
    }
    @Override public boolean onStopJob(JobParameters params){return false;}
}
