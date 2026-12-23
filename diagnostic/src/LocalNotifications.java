package dev.blood.android.data;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;

/** User-visible notifications only; no hidden services and no permission request here. */
public final class LocalNotifications {
    static final String CHANNEL="blood_sdk_local";
    private LocalNotifications(){}
    public static boolean permitted(Context c){
        if(Build.VERSION.SDK_INT>=33 && c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return false;
        NotificationManager n=c.getSystemService(NotificationManager.class);
        if(n==null || !n.areNotificationsEnabled())return false;
        NotificationChannel channel=n.getNotificationChannel(CHANNEL);
        return channel==null || channel.getImportance()!=NotificationManager.IMPORTANCE_NONE;
    }
    public static boolean post(Context c,int id,String title,String body){
        NotificationManager n=c.getSystemService(NotificationManager.class);
        if(n==null || !permitted(c))return false;
        n.createNotificationChannel(new NotificationChannel(CHANNEL,"App updates",NotificationManager.IMPORTANCE_DEFAULT));
        int icon=c.getApplicationInfo().icon;
        if(icon==0)icon=android.R.drawable.ic_dialog_info;
        Notification notification=new Notification.Builder(c,CHANNEL).setSmallIcon(icon)
            .setContentTitle(title).setContentText(body).setAutoCancel(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE).build();
        n.notify("blood-sdk",id,notification);
        return true;
    }
    public static void cancel(Context c,int id){
        NotificationManager n=c.getSystemService(NotificationManager.class);
        if(n!=null)n.cancel("blood-sdk",id);
    }
}
