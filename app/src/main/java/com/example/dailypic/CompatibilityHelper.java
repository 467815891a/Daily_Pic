package com.example.dailypic;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.os.Build;
import android.util.Log;

/**
 * Android 4.4.2 兼容性助手类
 * 处理不同 Android 版本的兼容性问题
 */
public class CompatibilityHelper {
    private static final String TAG = "CompatibilityHelper";
    
    /**
     * 检查设备是否支持光线传感器
     * @param context 应用上下文
     * @return true 如果支持光线传感器，false 如果不支持
     */
    public static boolean isLightSensorSupported(Context context) {
        try {
            SensorManager sensorManager = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
            if (sensorManager != null) {
                Sensor lightSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT);
                boolean supported = lightSensor != null;
                Log.d(TAG, "Light sensor supported: " + supported + 
                    (supported ? " (" + lightSensor.getName() + ")" : ""));
                return supported;
            }
        } catch (Exception e) {
            Log.e(TAG, "Error checking light sensor support", e);
        }
        return false;
    }
    
    /**
     * 获取适合当前 Android 版本的亮度调节模式描述
     * @return 描述文本
     */
    public static String getBrightnessModeDescription() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            return "自动亮度调节（基于环境光）";
        } else {
            return "手动亮度调节";
        }
    }
    
    /**
     * 检查是否需要特殊处理 Android 4.4.2 的兼容性问题
     * @return true 如果是 Android 4.4.2 或更低版本
     */
    public static boolean isKitKatOrLower() {
        return Build.VERSION.SDK_INT <= Build.VERSION_CODES.KITKAT;
    }
    
    /**
     * 获取友好的 Android 版本名称
     * @return 版本名称
     */
    public static String getFriendlyVersionName() {
        switch (Build.VERSION.SDK_INT) {
            case Build.VERSION_CODES.KITKAT:
                return "Android 4.4 (KitKat)";
            case Build.VERSION_CODES.KITKAT_WATCH:
                return "Android 4.4W (KitKat Watch)";
            default:
                return "Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")";
        }
    }
    
    /**
     * 检查设备是否支持屏幕唤醒功能
     * @param context 应用上下文
     * @return true 如果支持屏幕唤醒
     */
    public static boolean isScreenWakeSupported(Context context) {
        try {
            android.os.PowerManager powerManager = (android.os.PowerManager) context.getSystemService(Context.POWER_SERVICE);
            return powerManager != null;
        } catch (Exception e) {
            Log.e(TAG, "Error checking screen wake support", e);
            return false;
        }
    }
    
    /**
     * 获取屏幕控制相关的权限说明
     * @return 权限说明文本
     */
    public static String getScreenControlPermissionInfo() {
        if (isKitKatOrLower()) {
            return "Android 4.4.2设备，使用标准WAKE_LOCK权限即可";
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return "Android 6.0-11设备，需要忽略电池优化设置";
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return "Android 12+设备，需要精确闹钟权限";
        }
        return "设备权限要求未知";
    }
}