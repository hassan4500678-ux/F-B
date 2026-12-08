package com.fb.erp;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;

/**
 * On-phone reminders (no internet needed).
 * The page sends the list with ErpApp.setReminders(json):
 * [{id, h, m, title, text, skipFri, flag, on}]
 * "flag" skips the reminder when the page already marked it done today
 * (for example "checkin" after the employee checked in).
 */
public class ReminderReceiver extends BroadcastReceiver {
    static final String ACTION = "com.fb.erp.REMIND";
    static final String CHANNEL = "reminders";

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("fb_erp", Context.MODE_PRIVATE); }

    static String today() { return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().getTime()); }

    static PendingIntent pi(Context c, int id) {
        Intent i = new Intent(c, ReminderReceiver.class);
        i.setAction(ACTION);
        i.putExtra("id", id);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        return PendingIntent.getBroadcast(c, 1000 + id, i, flags);
    }

    /** Cancels all old alarms and schedules the next time for each reminder that is on. */
    static void scheduleAll(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        for (int id = 1; id <= 10; id++) am.cancel(pi(c, id));
        try {
            JSONArray list = new JSONArray(prefs(c).getString("reminders", "[]"));
            for (int k = 0; k < list.length(); k++) {
                JSONObject r = list.getJSONObject(k);
                if (!r.optBoolean("on", true)) continue;
                schedule(c, am, r);
            }
        } catch (Exception ignored) { }
    }

    static void schedule(Context c, AlarmManager am, JSONObject r) {
        Calendar t = Calendar.getInstance();
        t.set(Calendar.HOUR_OF_DAY, r.optInt("h", 9));
        t.set(Calendar.MINUTE, r.optInt("m", 0));
        t.set(Calendar.SECOND, 0);
        t.set(Calendar.MILLISECOND, 0);
        if (t.getTimeInMillis() <= System.currentTimeMillis() + 30000) t.add(Calendar.DAY_OF_YEAR, 1);
        int id = r.optInt("id", 1);
        // Inexact window of 5 minutes: no special permission needed and battery friendly.
        am.setWindow(AlarmManager.RTC_WAKEUP, t.getTimeInMillis(), 5 * 60 * 1000L, pi(c, id));
    }

    @Override
    public void onReceive(Context c, Intent intent) {
        String a = intent.getAction();
        if (!ACTION.equals(a)) { scheduleAll(c); return; }   // boot or app update
        int id = intent.getIntExtra("id", 0);
        try {
            JSONArray list = new JSONArray(prefs(c).getString("reminders", "[]"));
            for (int k = 0; k < list.length(); k++) {
                JSONObject r = list.getJSONObject(k);
                if (r.optInt("id") != id) continue;
                boolean skip = !r.optBoolean("on", true);
                if (r.optBoolean("skipFri", true) && Calendar.getInstance().get(Calendar.DAY_OF_WEEK) == Calendar.FRIDAY) skip = true;
                String flag = r.optString("flag", "");
                if (flag.length() > 0 && today().equals(prefs(c).getString("flag_" + flag, ""))) skip = true;
                if (!skip) post(c, id, r.optString("title", "FB ERP"), r.optString("text", ""));
                AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
                if (am != null && r.optBoolean("on", true)) schedule(c, am, r);   // next day
            }
        } catch (Exception ignored) { }
    }

    static void post(Context c, int id, String title, String text) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Reminders", NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("Check in, daily form and target reminders");
            nm.createNotificationChannel(ch);
        }
        Intent open = new Intent(c, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent tap = PendingIntent.getActivity(c, 2000 + id, open, flags);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CHANNEL) : new Notification.Builder(c);
        b.setSmallIcon(R.drawable.ic_notify)
         .setContentTitle(title)
         .setContentText(text)
         .setStyle(new Notification.BigTextStyle().bigText(text))
         .setContentIntent(tap)
         .setAutoCancel(true);
        if (Build.VERSION.SDK_INT < 26) b.setPriority(Notification.PRIORITY_HIGH).setDefaults(Notification.DEFAULT_ALL);
        try { nm.notify(id, b.build()); } catch (Exception ignored) { }   // permission may be off
    }
}
