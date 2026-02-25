package com.example.dailypic;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.util.Log;

public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        Log.d("BootReceiver", "收到广播: " + intent.getAction());
        
        if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction()) || 
            "android.intent.action.QUICKBOOT_POWERON".equals(intent.getAction())) {

            Log.d("BootReceiver", "处理开机完成广播");
            
            // 读取开机自动启动设置
            SharedPreferences sharedPreferences = context.getSharedPreferences("DailyPic", Context.MODE_PRIVATE);
            boolean autoStart = sharedPreferences.getBoolean("autoStart", false);
            
            Log.d("BootReceiver", "开机自启设置: " + autoStart);

            if (autoStart) {
                Log.d("BootReceiver", "准备启动应用");
                
                // 启动主活动
                Intent mainIntent = new Intent(context, MainActivity.class);
                mainIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    context.startActivity(mainIntent);
                    Log.d("BootReceiver", "主活动启动成功");
                } catch (Exception e) {
                    Log.e("BootReceiver", "主活动启动失败", e);
                }

                // 启动同步服务
                Intent syncIntent = new Intent(context, SyncService.class);
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        context.startForegroundService(syncIntent);
                        Log.d("BootReceiver", "前台服务启动成功");
                    } else {
                        context.startService(syncIntent);
                        Log.d("BootReceiver", "后台服务启动成功");
                    }
                } catch (Exception e) {
                    Log.e("BootReceiver", "服务启动失败", e);
                }
            } else {
                Log.d("BootReceiver", "开机自启已禁用，不启动应用");
            }
            
            // 无论是否启动主应用，都设置定时熄屏闹钟
            boolean scheduledScreenOff = sharedPreferences.getBoolean("scheduledScreenOff", false);
            if (scheduledScreenOff) {
                Log.d("BootReceiver", "设置定时熄屏闹钟");
                String screenOffStartTime = sharedPreferences.getString("screenOffStartTime", "23:00");
                String screenOffEndTime = sharedPreferences.getString("screenOffEndTime", "07:00");
                AlarmManagerHelper.setScreenOffAlarms(context, screenOffStartTime, screenOffEndTime);
            } else {
                Log.d("BootReceiver", "取消定时熄屏闹钟");
                AlarmManagerHelper.cancelScreenOffAlarms(context);
            }
            
            // 无论是否启动主应用，都设置定时同步闹钟（如果启用）
            boolean downloadFromServer = sharedPreferences.getBoolean("downloadFromServer", true);
            if (downloadFromServer) {
                Log.d("BootReceiver", "设置定时同步闹钟");
                AlarmManagerHelper.setDailySyncAlarm(context);
            } else {
                Log.d("BootReceiver", "取消定时同步闹钟");
                AlarmManagerHelper.cancelDailySyncAlarm(context);
            }
        }
    }
}
