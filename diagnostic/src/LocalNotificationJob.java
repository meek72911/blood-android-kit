package dev.blood.android.data;

import android.app.job.JobParameters;
import android.app.job.JobService;

/** Opt-in scheduler service; intentionally supports only bounded local notifications. */
public final class LocalNotificationJob extends JobService {
    @Override public boolean onStartJob(JobParameters p){
        try{
            String title=p.getExtras().getString("title","");
            String body=p.getExtras().getString("body","");
            if(DataLimits.text(title,128)&&DataLimits.text(body,512)&&!title.isEmpty())
                LocalNotifications.post(this,p.getExtras().getInt("notificationId"),title,body);
        }catch(RuntimeException ignored){
            // Never log user content. No retry storm.
        }
        return false;
    }
    @Override public boolean onStopJob(JobParameters p){return false;}
}
