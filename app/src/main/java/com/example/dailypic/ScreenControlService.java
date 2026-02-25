package com.example.dailypic;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;

import androidx.core.app.NotificationCompat;

public class ScreenControlService extends Service {

    private static final String TAG = "ScreenControlService";
    public static final String ACTION_TURN_SCREEN_OFF = "com.example.dailypic.TURN_SCREEN_OFF";
    public static final String ACTION_TURN_SCREEN_ON = "com.example.dailypic.TURN_SCREEN_ON";
    public static final String ACTION_KEEP_SCREEN_ON = "com.example.dailypic.KEEP_SCREEN_ON";
    public static final String ACTION_KEEP_SCREEN_OFF = "com.example.dailypic.KEEP_SCREEN_OFF";
    
    private static final int NOTIFICATION_ID = 1001;
    private static final String CHANNEL_ID = "screen_control_channel";
    private PowerManager.WakeLock wakeLock;

    @Override
    public void onCreate() {
        super.onCreate();
        Log.d(TAG, "ScreenControlService onCreate");
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null) {
            String action = intent.getAction();
            Log.d(TAG, "onStartCommand with action: " + action);
            
            if (ACTION_TURN_SCREEN_OFF.equals(action)) {
                turnScreenOff();
            } else if (ACTION_TURN_SCREEN_ON.equals(action)) {
                turnScreenOn();
            }
        }
        return START_NOT_STICKY;
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                "Screen Control",
                NotificationManager.IMPORTANCE_LOW
            );
            channel.setDescription("用于屏幕控制服务");
            NotificationManager notificationManager = getSystemService(NotificationManager.class);
            if (notificationManager != null) {
                notificationManager.createNotificationChannel(channel);
            }
        }
    }

    private Notification createNotification() {
        Intent notificationIntent = new Intent(this, MainActivity.class);
        PendingIntent pendingIntent = PendingIntent.getActivity(
            this, 0, notificationIntent, 
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0
        );

        return new NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("屏幕控制")
            .setContentText("正在唤醒屏幕")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentIntent(pendingIntent)
            .build();
    }

    private void turnScreenOff() {
        Log.d(TAG, "Turning screen off by clearing FLAG_KEEP_SCREEN_ON");
        
        try {
            Intent broadcast = new Intent(ACTION_KEEP_SCREEN_OFF);
            broadcast.setPackage(getPackageName());
            sendBroadcast(broadcast);
            
            Log.d(TAG, "Screen off broadcast sent successfully");
        } catch (Exception e) {
            Log.e(TAG, "Error sending screen off broadcast", e);
        }
        
        Log.d(TAG, "Screen off command completed, system will handle screen timeout");
        
        // 延迟停止服务确保广播发送完成
        new android.os.Handler().postDelayed(this::stopSelf, 1000);
    }

    private void turnScreenOn() {
        Log.d(TAG, "Attempting to wake up screen");
        
        try {
            PowerManager powerManager = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (powerManager != null) {
                if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.KITKAT) {
                    Log.d(TAG, "Using SCREEN_BRIGHT_WAKE_LOCK for Android 4.4.2 and lower");
                    wakeLock = powerManager.newWakeLock(
                        PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP,
                        "dailypic:ScreenWake"
                    );
                    wakeLock.acquire(5000);
                    
                    // 使用 Handler 替代 Thread 避免内存泄漏
                    new android.os.Handler().postDelayed(() -> {
                        if (wakeLock != null && wakeLock.isHeld()) {
                            wakeLock.release();
                            Log.d(TAG, "SCREEN_BRIGHT_WAKE_LOCK released");
                        }
                    }, 5000);
                } else {
                    Log.d(TAG, "Using PARTIAL_WAKE_LOCK with foreground service for Android 5.0+");
                    
                    startForeground(NOTIFICATION_ID, createNotification());
                    
                    wakeLock = powerManager.newWakeLock(
                        PowerManager.PARTIAL_WAKE_LOCK,
                        "dailypic:PartialWake"
                    );
                    wakeLock.acquire(5000);
                    
                    // 使用 Handler 替代 Thread 避免内存泄漏
                    new android.os.Handler().postDelayed(() -> {
                        if (wakeLock != null && wakeLock.isHeld()) {
                            wakeLock.release();
                            Log.d(TAG, "PARTIAL_WAKE_LOCK released");
                        }
                        stopForeground(true);
                    }, 5000);
                }
                
                Log.d(TAG, "Screen wake lock acquired successfully");
            } else {
                Log.e(TAG, "PowerManager is null, cannot wake screen");
            }
        } catch (Exception e) {
            Log.e(TAG, "Error waking screen", e);
        }
        
        Intent broadcast = new Intent(ACTION_KEEP_SCREEN_ON);
        broadcast.setPackage(getPackageName());
        sendBroadcast(broadcast);
        
        Log.d(TAG, "Screen on command completed");
        
        new Handler().postDelayed(this::stopSelf, 6000);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
        Log.d(TAG, "ScreenControlService onDestroy");
    }
    
    private static class Handler extends android.os.Handler {
        public Handler() {
            super(android.os.Looper.getMainLooper());
        }
    }
}
