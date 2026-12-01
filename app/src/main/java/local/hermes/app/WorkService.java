package local.hermes.app;

import android.app.Notification;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

import androidx.core.app.ServiceCompat;

/**
 * Runs only while Hermes is busy. Being a foreground service stops Android from freezing
 * the app in the background, so it can notice when the task finishes and alert you.
 */
public class WorkService extends Service {
    private static final String EXTRA_TITLE = "title";

    static void start(Context ctx, String title) {
        Intent i = new Intent(ctx, WorkService.class).putExtra(EXTRA_TITLE, title);
        try {
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i);
            else ctx.startService(i);
        } catch (RuntimeException ignored) {
            // e.g. not allowed to start from the background; the screen-on/notify logic still
            // works while the app is visible.
        }
    }

    static void stop(Context ctx) {
        ctx.stopService(new Intent(ctx, WorkService.class));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String title = intent != null ? intent.getStringExtra(EXTRA_TITLE) : null;
        Notification n = Notifier.builder(this, Notifier.CH_WORKING)
                .setSmallIcon(R.drawable.ic_notify)
                .setContentTitle("Hermes is working…")
                .setContentText(title != null && !title.isEmpty() ? title : "You'll get a notification when it's done.")
                .setContentIntent(Notifier.openApp(this))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setProgress(0, 0, true)
                .build();
        int type = Build.VERSION.SDK_INT >= 34 ? ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE : 0;
        try {
            ServiceCompat.startForeground(this, Notifier.ID_WORKING, n, type);
        } catch (RuntimeException e) {
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        stopSelf(); // app swiped away from recents
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
