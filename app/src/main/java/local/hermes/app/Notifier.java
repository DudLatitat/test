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
import android.service.notification.StatusBarNotification;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.app.Person;
import androidx.core.content.pm.ShortcutInfoCompat;
import androidx.core.content.pm.ShortcutManagerCompat;
import androidx.core.graphics.drawable.IconCompat;

import java.util.List;

/**
 * Notifications:
 *  - "Hermes is working…" — ongoing, silent, but in the normal (not "Silent") section.
 *  - "Task finished" — a conversation from "Hermes". Every finished task is added to the same
 *    conversation, so they stay grouped in one notification, and Android lets you mark it as a
 *    Priority conversation (long-press → Priority) so it sits at the top of the shade.
 */
final class Notifier {
    static final String CH_WORKING = "task_running";
    static final String CH_DONE = "task_done";
    static final int ID_WORKING = 1;
    static final int ID_DONE = 10;
    private static final String SHORTCUT_ID = "hermes_chat";
    private static final int MAX_MESSAGES = 8;

    private Notifier() {}

    static void ensureChannels(Context ctx) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = ctx.getSystemService(NotificationManager.class);
        // Channels from v1.2 had the "working" one at LOW importance (Silent section). A channel's
        // importance can't be raised after creation, so replace them.
        nm.deleteNotificationChannel("working");
        nm.deleteNotificationChannel("done");

        NotificationChannel working = new NotificationChannel(CH_WORKING, "Task in progress",
                NotificationManager.IMPORTANCE_DEFAULT);
        working.setDescription("Shown while Hermes is working, so the app keeps watching in the background.");
        working.setSound(null, null);
        working.enableVibration(false);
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

    static boolean allowed(Context ctx) {
        return Build.VERSION.SDK_INT < 33 || ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED;
    }

    static Notification working(Context ctx, String chatTitle, long since) {
        ensureChannels(ctx);
        return new NotificationCompat.Builder(ctx, CH_WORKING)
                .setSmallIcon(R.drawable.ic_notify)
                .setContentTitle("Hermes is working…")
                .setContentText(chatTitle != null && !chatTitle.isEmpty()
                        ? chatTitle : "You'll get a notification when it's done.")
                .setWhen(since)
                .setShowWhen(true)
                .setUsesChronometer(true) // elapsed time instead of a progress bar
                .setContentIntent(openApp(ctx))
                .setOngoing(true)
                .setSilent(true)
                .setOnlyAlertOnce(true)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .build();
    }

    private static Person hermes(Context ctx) {
        return new Person.Builder()
                .setName("Hermes")
                .setKey("hermes")
                .setBot(true)
                .setIcon(IconCompat.createWithResource(ctx, R.mipmap.ic_launcher))
                .build();
    }

    /** Conversation notifications need a long-lived shortcut to be eligible for "Priority". */
    private static void ensureShortcut(Context ctx) {
        Intent open = new Intent(ctx, MainActivity.class).setAction(Intent.ACTION_VIEW);
        ShortcutInfoCompat s = new ShortcutInfoCompat.Builder(ctx, SHORTCUT_ID)
                .setShortLabel("Hermes")
                .setLongLabel("Open Hermes")
                .setIcon(IconCompat.createWithResource(ctx, R.mipmap.ic_launcher))
                .setIntent(open)
                .setLongLived(true)
                .setPerson(hermes(ctx))
                .setRank(1) // keep "Change server" first in the launcher menu
                .build();
        try {
            ShortcutManagerCompat.pushDynamicShortcut(ctx, s);
        } catch (RuntimeException ignored) {
        }
    }

    /** Adds a line to the "Hermes" conversation notification. */
    static void showDone(Context ctx, String line) {
        if (!allowed(ctx)) return;
        ensureChannels(ctx);
        ensureShortcut(ctx);
        Person hermes = hermes(ctx);

        // Continue the existing conversation if it's still in the shade; start fresh if dismissed.
        NotificationCompat.MessagingStyle style = null;
        for (StatusBarNotification sbn : ctx.getSystemService(NotificationManager.class).getActiveNotifications()) {
            if (sbn.getId() == ID_DONE) {
                style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(sbn.getNotification());
                break;
            }
        }
        if (style == null) style = new NotificationCompat.MessagingStyle(new Person.Builder().setName("You").build());
        style.addMessage(line, System.currentTimeMillis(), hermes);
        List<NotificationCompat.MessagingStyle.Message> msgs = style.getMessages();
        while (msgs.size() > MAX_MESSAGES) msgs.remove(0);

        Notification n = new NotificationCompat.Builder(ctx, CH_DONE)
                .setSmallIcon(R.drawable.ic_notify)
                .setStyle(style)
                .setShortcutId(SHORTCUT_ID)
                .setContentIntent(openApp(ctx))
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setDefaults(NotificationCompat.DEFAULT_ALL)
                .setNumber(msgs.size())
                .build();
        try {
            NotificationManagerCompat.from(ctx).notify(ID_DONE, n);
        } catch (SecurityException ignored) {
        }
    }
}
