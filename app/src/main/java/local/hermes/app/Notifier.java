package local.hermes.app;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

/** Notification channels and helpers. */
final class Notifier {
    static final String CH_WORKING = "working";
    static final String CH_DONE = "done";
    static final int ID_WORKING = 1;
    private static int nextId = 100;

    private Notifier() {}

    static void ensureChannels(Context ctx) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = ctx.getSystemService(NotificationManager.class);
        NotificationChannel working = new NotificationChannel(CH_WORKING, "Task in progress",
                NotificationManager.IMPORTANCE_LOW);
        working.setDescription("Shown while Hermes is working, so the app keeps watching in the background.");
        working.setShowBadge(false);
        NotificationChannel done = new NotificationChannel(CH_DONE, "Task finished",
                NotificationManager.IMPORTANCE_HIGH);
        done.setDescription("Alerts you when Hermes finishes a task.");
        nm.createNotificationChannel(working);
        nm.createNotificationChannel(done);
    }

    static PendingIntent openApp(Context ctx) {
        Intent i = new Intent(ctx, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(ctx, 0, i,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    @SuppressWarnings("deprecation")
    static Notification.Builder builder(Context ctx, String channel) {
        ensureChannels(ctx);
        return Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(ctx, channel) : new Notification.Builder(ctx);
    }

    static boolean allowed(Context ctx) {
        return Build.VERSION.SDK_INT < 33 || ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED;
    }

    @SuppressWarnings("deprecation")
    static void showDone(Context ctx, String title, String text) {
        if (!allowed(ctx)) return;
        Notification n = builder(ctx, CH_DONE)
                .setSmallIcon(R.drawable.ic_notify)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(openApp(ctx))
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_MESSAGE)
                .setPriority(Notification.PRIORITY_HIGH)
                .setDefaults(Notification.DEFAULT_ALL)
                .build();
        ctx.getSystemService(NotificationManager.class).notify(nextId++, n);
    }
}
