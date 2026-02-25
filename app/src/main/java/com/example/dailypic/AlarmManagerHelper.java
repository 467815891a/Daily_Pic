package com.example.dailypic;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.util.Log;

import java.util.Calendar;

public class AlarmManagerHelper {

    private static final String TAG = "AlarmManagerHelper";
    private static final int ALARM_ID = 1001;
    private static final int SCREEN_OFF_ALARM_ID = 1002;
    private static final int SCREEN_ON_ALARM_ID = 1003;

    public static void setDailySyncAlarm(Context context) {
        AlarmManager alarmManager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager == null) {
            Log.e(TAG, "AlarmManager is null");
            return;
        }

        Intent intent = new Intent(context, SyncService.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent pendingIntent = PendingIntent.getService(
                context, ALARM_ID, intent, flags);

        SharedPreferences sharedPreferences = context.getSharedPreferences("DailyPic", Context.MODE_PRIVATE);
        String refreshTime = sharedPreferences.getString("dailyRefreshTime", "08:00");
        
        int hour = 8;
        int minute = 0;
        try {
            String[] timeParts = refreshTime.split(":");
            if (timeParts.length == 2) {
                hour = Integer.parseInt(timeParts[0]);
                minute = Integer.parseInt(timeParts[1]);
                if (hour < 0 || hour > 23) hour = 8;
                if (minute < 0 || minute > 59) minute = 0;
            }
        } catch (Exception e) {
            hour = 8;
        }

        Calendar calendar = Calendar.getInstance();
        calendar.setTimeInMillis(System.currentTimeMillis());
        calendar.set(Calendar.HOUR_OF_DAY, hour);
        calendar.set(Calendar.MINUTE, minute);
        calendar.set(Calendar.SECOND, 0);

        if (calendar.getTimeInMillis() < System.currentTimeMillis()) {
            calendar.add(Calendar.DAY_OF_YEAR, 1);
        }

        try {
            boolean canScheduleExact = true;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                canScheduleExact = alarmManager.canScheduleExactAlarms();
            }
            
            if (canScheduleExact) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, calendar.getTimeInMillis(), pendingIntent);
                } else {
                    alarmManager.setExact(AlarmManager.RTC_WAKEUP, calendar.getTimeInMillis(), pendingIntent);
                }
                Log.d(TAG, "Exact alarm scheduled for " + refreshTime);
            } else {
                alarmManager.set(AlarmManager.RTC_WAKEUP, calendar.getTimeInMillis(), pendingIntent);
                Log.w(TAG, "Exact alarm permission not granted, using inexact alarm");
            }
        } catch (SecurityException e) {
            Log.e(TAG, "SecurityException when scheduling alarm", e);
            alarmManager.set(AlarmManager.RTC_WAKEUP, calendar.getTimeInMillis(), pendingIntent);
        }
    }

    public static void cancelDailySyncAlarm(Context context) {
        AlarmManager alarmManager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager == null) {
            Log.e(TAG, "AlarmManager is null");
            return;
        }
        Intent intent = new Intent(context, SyncService.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent pendingIntent = PendingIntent.getService(
                context, ALARM_ID, intent, flags);
        alarmManager.cancel(pendingIntent);
        Log.d(TAG, "Alarm cancelled");
    }

    public static void setScreenOffAlarms(Context context, String screenOffStartTime, String screenOffEndTime) {
        AlarmManager alarmManager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager == null) {
            Log.e(TAG, "AlarmManager is null");
            return;
        }

        Log.d(TAG, "Setting screen off alarms: " + screenOffStartTime + " ~ " + screenOffEndTime);

        setScreenAlarm(context, alarmManager, screenOffStartTime, ScreenControlService.ACTION_TURN_SCREEN_OFF, SCREEN_OFF_ALARM_ID);

        setScreenAlarm(context, alarmManager, screenOffEndTime, ScreenControlService.ACTION_TURN_SCREEN_ON, SCREEN_ON_ALARM_ID);
    }

    private static void setScreenAlarm(Context context, AlarmManager alarmManager, String timeStr, String action, int alarmId) {
        int hour = 0;
        int minute = 0;
        try {
            String[] timeParts = timeStr.split(":");
            if (timeParts.length == 2) {
                hour = Integer.parseInt(timeParts[0]);
                minute = Integer.parseInt(timeParts[1]);
                if (hour < 0 || hour > 23) hour = 0;
                if (minute < 0 || minute > 59) minute = 0;
            }
        } catch (Exception e) {
            hour = 0;
            minute = 0;
        }

        Intent intent = new Intent(context, ScreenControlService.class);
        intent.setAction(action);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent pendingIntent = PendingIntent.getService(context, alarmId, intent, flags);

        Calendar calendar = Calendar.getInstance();
        calendar.setTimeInMillis(System.currentTimeMillis());
        calendar.set(Calendar.HOUR_OF_DAY, hour);
        calendar.set(Calendar.MINUTE, minute);
        calendar.set(Calendar.SECOND, 0);

        long triggerTime = calendar.getTimeInMillis();
        boolean isTomorrow = false;
        
        if (triggerTime <= System.currentTimeMillis()) {
            calendar.add(Calendar.DAY_OF_YEAR, 1);
            triggerTime = calendar.getTimeInMillis();
            isTomorrow = true;
        }

        try {
            boolean canScheduleExact = true;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                canScheduleExact = alarmManager.canScheduleExactAlarms();
            }
            
            String targetDate = isTomorrow ? "tomorrow" : "today";
            Log.d(TAG, String.format("Scheduling screen alarm - Time: %s (%s), Action: %s, Alarm ID: %d", 
                timeStr, targetDate, action, alarmId));
            Log.d(TAG, String.format("Trigger time: %d (current: %d)", triggerTime, System.currentTimeMillis()));
            
            if (canScheduleExact) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerTime, pendingIntent);
                } else {
                    alarmManager.setExact(AlarmManager.RTC_WAKEUP, triggerTime, pendingIntent);
                }
                Log.d(TAG, "Exact screen alarm scheduled successfully for " + timeStr + " with action " + action);
            } else {
                alarmManager.set(AlarmManager.RTC_WAKEUP, triggerTime, pendingIntent);
                Log.w(TAG, "Exact alarm permission not granted, using inexact alarm for screen control at " + timeStr);
            }
        } catch (SecurityException e) {
            Log.e(TAG, "SecurityException when scheduling screen alarm for " + timeStr, e);
            alarmManager.set(AlarmManager.RTC_WAKEUP, triggerTime, pendingIntent);
        } catch (Exception e) {
            Log.e(TAG, "Unexpected error scheduling screen alarm for " + timeStr, e);
            alarmManager.set(AlarmManager.RTC_WAKEUP, triggerTime, pendingIntent);
        }
    }

    public static void cancelScreenOffAlarms(Context context) {
        AlarmManager alarmManager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager == null) {
            Log.e(TAG, "AlarmManager is null");
            return;
        }

        Intent offIntent = new Intent(context, ScreenControlService.class);
        offIntent.setAction(ScreenControlService.ACTION_TURN_SCREEN_OFF);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent offPendingIntent = PendingIntent.getService(context, SCREEN_OFF_ALARM_ID, offIntent, flags);
        alarmManager.cancel(offPendingIntent);

        Intent onIntent = new Intent(context, ScreenControlService.class);
        onIntent.setAction(ScreenControlService.ACTION_TURN_SCREEN_ON);
        PendingIntent onPendingIntent = PendingIntent.getService(context, SCREEN_ON_ALARM_ID, onIntent, flags);
        alarmManager.cancel(onPendingIntent);

        Log.d(TAG, "Screen off alarms cancelled");
    }
}
