package com.example.dailypic;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.drawable.Drawable;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.RelativeLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.GestureDetectorCompat;
import androidx.multidex.MultiDex;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;

import java.io.File;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;

public class MainActivity extends AppCompatActivity implements SensorEventListener {

    private static final String TAG = "DailyPicMainActivity";
    private SensorManager sensorManager;
    private Sensor lightSensor;
    private boolean autoBrightnessEnabled;
    private int brightnessAdjustment = 50;
    private float lastLux = -1;
    private boolean keepScreenOn = true;
    private BroadcastReceiver screenControlReceiver;

    @Override
    protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(base);
        MultiDex.install(this);
    }

    private ImageView imageView;
    private TextView noImagesTextView;
    private TextView timeTextView;
    private List<String> imagePaths;
    private int currentIndex;
    private Handler handler;
    private Runnable autoSwitchRunnable;
    private Runnable ftpRefreshRunnable;
    private BroadcastReceiver ftpFileReceivedReceiver;
    private static final long FTP_REFRESH_DELAY_MS = 5000;
    private Runnable updateTimeRunnable;
    private int autoSwitchDuration;
    private GestureDetectorCompat gestureDetector;
    private SharedPreferences sharedPreferences;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        
        // 初始化 SharedPreferences
        sharedPreferences = getSharedPreferences("DailyPic", MODE_PRIVATE);
        
        // 设置屏幕方向
        setScreenOrientation();

        setContentView(R.layout.activity_main);
        
        // 初始化完成后再启动/停止 FTP 服务器服务
        // 这样可以先显示界面，再启动服务，提升用户体验
        boolean downloadFromServer = sharedPreferences.getBoolean("downloadFromServer", true);
        if (!downloadFromServer) {
            // 被动接收图片模式，启动 FTP 服务器服务
            startFtpServerService();
        } else {
            // 主动从服务器下载模式，停止 FTP 服务器服务
            stopFtpServerService();
        }

        // 实现沉浸式全屏模式
        hideSystemUI();

        // 禁止系统自动息屏
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        // 初始化控件
        imageView = findViewById(R.id.imageView);
        noImagesTextView = findViewById(R.id.noImagesTextView);
        timeTextView = findViewById(R.id.timeTextView);

        // 初始化时间更新 Runnable
        updateTimeRunnable = new Runnable() {
            @Override
            public void run() {
                updateCurrentTime();
                handler.postDelayed(this, 1000);
            }
        };

        // 初始化图片路径列表
        imagePaths = new ArrayList<>();
        currentIndex = 0;

        // 初始化手势检测器
        gestureDetector = new GestureDetectorCompat(this, new MyGestureListener());

        // 初始化自动切换
        autoSwitchDuration = sharedPreferences.getInt("autoSwitchDuration", 30); // 默认30秒
        handler = new Handler(Looper.getMainLooper());
        
        // 自动切换图片的Runnable
        autoSwitchRunnable = new Runnable() {
            @Override
            public void run() {
                // 仅轮播下一张，列表刷新由 FTP 传输完成事件触发
                showNextImage();
                handler.postDelayed(this, (long) autoSwitchDuration * 1000);
            }
        };
        
        // FTP 传输完成后延迟刷新图片列表的 Runnable
        ftpRefreshRunnable = new Runnable() {
            @Override
            public void run() {
                refreshAndShowImages();
            }
        };

        // 直接加载本地图片，不再检查存储权限
        loadLocalImages();
        
        // 设置定时同步闹钟
        if (downloadFromServer) {
            AlarmManagerHelper.setDailySyncAlarm(this);
        } else {
            AlarmManagerHelper.cancelDailySyncAlarm(this);
        }
        
        // 设置定时熄屏闹钟
        boolean scheduledScreenOff = sharedPreferences.getBoolean("scheduledScreenOff", false);
        if (scheduledScreenOff) {
            String screenOffStartTime = sharedPreferences.getString("screenOffStartTime", "23:00");
            String screenOffEndTime = sharedPreferences.getString("screenOffEndTime", "07:00");
            AlarmManagerHelper.setScreenOffAlarms(this, screenOffStartTime, screenOffEndTime);
        } else {
            AlarmManagerHelper.cancelScreenOffAlarms(this);
        }
        
        // 开始自动切换
        startAutoSwitch();

        // 初始化光线传感器
        initLightSensor();
        
        // 检查当前时间是否在熄屏时间段内
        checkCurrentTimeForScreenControl();
    }
    
    private void checkCurrentTimeForScreenControl() {
        boolean scheduledScreenOff = sharedPreferences.getBoolean("scheduledScreenOff", false);
        if (!scheduledScreenOff) {
            Log.d(TAG, "Scheduled screen off is disabled");
            return;
        }
        
        String screenOffStartTime = sharedPreferences.getString("screenOffStartTime", "23:00");
        String screenOffEndTime = sharedPreferences.getString("screenOffEndTime", "07:00");
        
        try {
            Calendar now = Calendar.getInstance();
            int currentHour = now.get(Calendar.HOUR_OF_DAY);
            int currentMinute = now.get(Calendar.MINUTE);
            int currentDayOfWeek = now.get(Calendar.DAY_OF_WEEK);
            
            String[] startParts = screenOffStartTime.split(":");
            int startHour = Integer.parseInt(startParts[0]);
            int startMinute = Integer.parseInt(startParts[1]);
            
            String[] endParts = screenOffEndTime.split(":");
            int endHour = Integer.parseInt(endParts[0]);
            int endMinute = Integer.parseInt(endParts[1]);
            
            int currentTimeInMinutes = currentHour * 60 + currentMinute;
            int startTimeInMinutes = startHour * 60 + startMinute;
            int endTimeInMinutes = endHour * 60 + endMinute;
            
            Log.d(TAG, String.format("Time check - Current: %02d:%02d (%d min), Start: %s (%d min), End: %s (%d min)",
                currentHour, currentMinute, currentTimeInMinutes, 
                screenOffStartTime, startTimeInMinutes,
                screenOffEndTime, endTimeInMinutes));
            
            boolean shouldTurnOff = false;
            
            // 处理跨天的时间段（如23:00到07:00）
            if (startTimeInMinutes <= endTimeInMinutes) {
                // 不跨天的情况（如09:00到17:00）
                shouldTurnOff = currentTimeInMinutes >= startTimeInMinutes && currentTimeInMinutes < endTimeInMinutes;
                Log.d(TAG, "Non-cross day time range detected");
            } else {
                // 跨天的情况（如23:00到07:00）
                shouldTurnOff = currentTimeInMinutes >= startTimeInMinutes || currentTimeInMinutes < endTimeInMinutes;
                Log.d(TAG, "Cross day time range detected");
            }
            
            Log.d(TAG, "Should turn off screen: " + shouldTurnOff);
            
            if (shouldTurnOff) {
                Log.d(TAG, String.format("Current time %02d:%02d is within screen off period [%s - %s], turning screen off",
                    currentHour, currentMinute, screenOffStartTime, screenOffEndTime));
                setKeepScreenOn(false);
            } else {
                Log.d(TAG, String.format("Current time %02d:%02d is outside screen off period [%s - %s], keeping screen on",
                    currentHour, currentMinute, screenOffStartTime, screenOffEndTime));
                setKeepScreenOn(true);
            }
        } catch (Exception e) {
            Log.e(TAG, "Error checking current time for screen control", e);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemUI();
        registerScreenControlReceiver();
        if (keepScreenOn) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        // 重新加载设置
        autoSwitchDuration = sharedPreferences.getInt("autoSwitchDuration", 30);
        // 重新设置屏幕方向
        setScreenOrientation();
        // 重新加载图片（内部已处理有图/无图两种展示，并按最新方向渲染）
        loadLocalImages();
        // 重新开始自动切换
        startAutoSwitch();
        // 注册 FTP 传输完成广播，改为传输后延迟刷新
        registerFtpReceiver();
        // 开始更新时间
        updateTimeDisplay();
        
        // 重新设置定时熄屏闹钟
        boolean scheduledScreenOff = sharedPreferences.getBoolean("scheduledScreenOff", false);
        if (scheduledScreenOff) {
            String screenOffStartTime = sharedPreferences.getString("screenOffStartTime", "23:00");
            String screenOffEndTime = sharedPreferences.getString("screenOffEndTime", "07:00");
            AlarmManagerHelper.setScreenOffAlarms(this, screenOffStartTime, screenOffEndTime);
        } else {
            AlarmManagerHelper.cancelScreenOffAlarms(this);
        }
        
        // 加载自动亮度设置
        loadAutoBrightnessSettings();
        
        // 检查当前时间是否在熄屏时间段内
        checkCurrentTimeForScreenControl();
        
        // 注册光线传感器监听
        registerLightSensor();
    }
    
    private void updateCurrentTime() {
        java.text.SimpleDateFormat sdf = new java.text.SimpleDateFormat("HH:mm", java.util.Locale.US);
        String currentTime = sdf.format(new java.util.Date());
        timeTextView.setText(currentTime);
    }
    
    private void updateTimeDisplay() {
        boolean showTimeOnImage = sharedPreferences.getBoolean("showTimeOnImage", false);
        if (showTimeOnImage) {
            timeTextView.setVisibility(View.VISIBLE);
            updateCurrentTime();
            handler.removeCallbacks(updateTimeRunnable);
            handler.post(updateTimeRunnable);
            updateTimePosition();
        } else {
            timeTextView.setVisibility(View.GONE);
            handler.removeCallbacks(updateTimeRunnable);
        }
    }
    
    private void updateTimePosition() {
        int orientationIndex = sharedPreferences.getInt("imageOrientation", 0);
        float rotation;
        
        int marginLarge = getResources().getDimensionPixelSize(R.dimen.time_margin_large);
        int marginNormal = getResources().getDimensionPixelSize(R.dimen.time_margin_normal);
        
        RelativeLayout.LayoutParams layoutParams = new RelativeLayout.LayoutParams(
            RelativeLayout.LayoutParams.WRAP_CONTENT,
            RelativeLayout.LayoutParams.WRAP_CONTENT
        );
        
        switch (orientationIndex) {
            case 1:
                rotation = 90f;
                layoutParams.addRule(RelativeLayout.ALIGN_PARENT_END);
                layoutParams.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM);
                layoutParams.setMargins(0, 0, marginNormal, marginLarge);
                break;
            case 2:
                rotation = 180f;
                layoutParams.addRule(RelativeLayout.ALIGN_PARENT_START);
                layoutParams.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM);
                layoutParams.setMargins(marginLarge, 0, 0, marginNormal);
                break;
            case 3:
                rotation = 270f;
                layoutParams.addRule(RelativeLayout.ALIGN_PARENT_START);
                layoutParams.addRule(RelativeLayout.ALIGN_PARENT_TOP);
                layoutParams.setMargins(marginNormal, marginLarge, 0, 0);
                break;
            default:
                rotation = 0f;
                layoutParams.addRule(RelativeLayout.ALIGN_PARENT_END);
                layoutParams.addRule(RelativeLayout.ALIGN_PARENT_TOP);
                layoutParams.setMargins(0, marginNormal, marginLarge, 0);
                break;
        }
        
        timeTextView.setLayoutParams(layoutParams);
        timeTextView.setRotation(rotation);
    }
    
    private void setScreenOrientation() {
        // 对于所有设备，我们通过旋转ImageView来实现图片方向控制
        // 这个逻辑将在showImage方法中实现
    }

    @Override
    protected void onPause() {
        super.onPause();
        stopAutoSwitch();
        handler.removeCallbacks(ftpRefreshRunnable);
        unregisterFtpReceiver();
        handler.removeCallbacks(updateTimeRunnable);
        unregisterLightSensor();
        unregisterScreenControlReceiver();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        return gestureDetector.onTouchEvent(event) || super.onTouchEvent(event);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        gestureDetector.onTouchEvent(ev);
        return super.dispatchTouchEvent(ev);
    }

    @Override
    public boolean onKeyDown(int keyCode, android.view.KeyEvent event) {
        // 获取方向键功能随显示方向旋转的设置
        boolean rotateDpad = sharedPreferences.getBoolean("rotateDpad", false);
        // 获取图片显示方向设置
        int orientationIndex = sharedPreferences.getInt("imageOrientation", 0);
        
        // 应用方向键旋转
        int effectiveKeyCode = keyCode;
        if (rotateDpad) {
            switch (orientationIndex) {
                case 1: // 90度
                    effectiveKeyCode = rotateKeyCode90Degrees(keyCode);
                    break;
                case 2: // 180度
                    effectiveKeyCode = rotateKeyCode180Degrees(keyCode);
                    break;
                case 3: // 270度
                    effectiveKeyCode = rotateKeyCode270Degrees(keyCode);
                    break;
                default: // 0度
                    effectiveKeyCode = keyCode;
                    break;
            }
        }
        
        switch (effectiveKeyCode) {
            case android.view.KeyEvent.KEYCODE_DPAD_LEFT:
                showPreviousImage();
                return true;
            case android.view.KeyEvent.KEYCODE_DPAD_RIGHT:
                showNextImage();
                return true;
            case android.view.KeyEvent.KEYCODE_DPAD_UP:
            case android.view.KeyEvent.KEYCODE_DPAD_DOWN:
                openSettings();
                return true;
        }
        return super.onKeyDown(keyCode, event);
    }
    
    /**
     * 将方向键旋转90度
     */
    private int rotateKeyCode90Degrees(int keyCode) {
        switch (keyCode) {
            case android.view.KeyEvent.KEYCODE_DPAD_UP:
                return android.view.KeyEvent.KEYCODE_DPAD_RIGHT;
            case android.view.KeyEvent.KEYCODE_DPAD_RIGHT:
                return android.view.KeyEvent.KEYCODE_DPAD_DOWN;
            case android.view.KeyEvent.KEYCODE_DPAD_DOWN:
                return android.view.KeyEvent.KEYCODE_DPAD_LEFT;
            case android.view.KeyEvent.KEYCODE_DPAD_LEFT:
                return android.view.KeyEvent.KEYCODE_DPAD_UP;
            default:
                return keyCode;
        }
    }
    
    /**
     * 将方向键旋转180度
     */
    private int rotateKeyCode180Degrees(int keyCode) {
        switch (keyCode) {
            case android.view.KeyEvent.KEYCODE_DPAD_UP:
                return android.view.KeyEvent.KEYCODE_DPAD_DOWN;
            case android.view.KeyEvent.KEYCODE_DPAD_RIGHT:
                return android.view.KeyEvent.KEYCODE_DPAD_LEFT;
            case android.view.KeyEvent.KEYCODE_DPAD_DOWN:
                return android.view.KeyEvent.KEYCODE_DPAD_UP;
            case android.view.KeyEvent.KEYCODE_DPAD_LEFT:
                return android.view.KeyEvent.KEYCODE_DPAD_RIGHT;
            default:
                return keyCode;
        }
    }
    
    /**
     * 将方向键旋转270度
     */
    private int rotateKeyCode270Degrees(int keyCode) {
        switch (keyCode) {
            case android.view.KeyEvent.KEYCODE_DPAD_UP:
                return android.view.KeyEvent.KEYCODE_DPAD_LEFT;
            case android.view.KeyEvent.KEYCODE_DPAD_RIGHT:
                return android.view.KeyEvent.KEYCODE_DPAD_UP;
            case android.view.KeyEvent.KEYCODE_DPAD_DOWN:
                return android.view.KeyEvent.KEYCODE_DPAD_RIGHT;
            case android.view.KeyEvent.KEYCODE_DPAD_LEFT:
                return android.view.KeyEvent.KEYCODE_DPAD_DOWN;
            default:
                return keyCode;
        }
    }

    private void hideSystemUI() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Android 11+ 的处理方式
            WindowInsetsController insetsController = getWindow().getDecorView().getWindowInsetsController();
            if (insetsController != null) {
                insetsController.hide(
                        WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                insetsController.setSystemBarsBehavior(
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
            // Android 4.4+ 的处理方式
            View decorView = getWindow().getDecorView();
            int uiOptions = View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN;
            decorView.setSystemUiVisibility(uiOptions);
        } else {
            // 更老版本的处理方式
            View decorView = getWindow().getDecorView();
            int uiOptions = View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_FULLSCREEN;
            decorView.setSystemUiVisibility(uiOptions);
        }
    }



    private void loadLocalImages() {
        refreshImagePaths();

        if (!imagePaths.isEmpty()) {
            // 有图片，显示图片，隐藏提示
            showImage(currentIndex);
        } else {
            // 无图片，显示提示，等待 FTP 传输完成事件触发刷新
            showNoImagesTip();
        }
    }

    /**
     * 扫描图片目录，按设置排序或打乱后返回图片路径列表
     */
    private List<String> scanImagePaths() {
        List<String> paths = new ArrayList<>();
        File imageDir = new File(getFilesDir(), "images");
        if (!imageDir.exists()) {
            boolean created = imageDir.mkdirs();
            if (!created) {
                Log.e(TAG, "Failed to create image directory");
            }
        }
        if (imageDir.exists() && imageDir.isDirectory()) {
            File[] files = imageDir.listFiles();
            if (files != null) {
                for (File file : files) {
                    if (isImageFile(file.getName())) {
                        paths.add(file.getAbsolutePath());
                    }
                }
            }
        }

        // 检查是否启用图片乱序展示
        boolean shuffleImages = sharedPreferences.getBoolean("shuffleImages", false);
        if (shuffleImages && !paths.isEmpty()) {
            // 启用乱序展示，打乱图片顺序
            Collections.shuffle(paths);
            Log.d(TAG, "Images shuffled, total: " + paths.size());
        } else if (!shuffleImages && !paths.isEmpty()) {
            // 按文件名排序展示
            Collections.sort(paths);
            Log.d(TAG, "Images sorted by filename, total: " + paths.size());
        }

        return paths;
    }

    /**
     * 重新扫描目录并刷新图片列表，保证文件列表是最新的。
     * 仅更新列表与当前索引，不触发图片渲染，由调用方决定后续展示。
     */
    private void refreshImagePaths() {
        String currentPath = (currentIndex >= 0 && currentIndex < imagePaths.size())
                ? imagePaths.get(currentIndex) : null;

        List<String> paths = scanImagePaths();

        int newIndex = 0;
        if (currentPath != null) {
            int index = paths.indexOf(currentPath);
            if (index >= 0) {
                // 当前图片仍存在，保持在这一张上，避免刷新后跳图
                newIndex = index;
            } else {
                // 当前图片已被删除，就近回退到最后一张
                newIndex = Math.min(currentIndex, paths.size() - 1);
            }
        }
        currentIndex = Math.max(newIndex, 0);

        imagePaths.clear();
        imagePaths.addAll(paths);
    }

    /**
     * 图片加载成功后恢复正常展示
     */
    private void showImageView() {
        imageView.setVisibility(View.VISIBLE);
        noImagesTextView.setVisibility(View.GONE);
    }

    /**
     * 没有图片时显示提示
     */
    private void showNoImagesTip() {
        imageView.setVisibility(View.GONE);
        noImagesTextView.setVisibility(View.VISIBLE);
        noImagesTextView.setText(getString(R.string.no_images));
        noImagesTextView.setRotation(getImageRotation());
    }

    /**
     * 图片打开失败时提示文件损坏
     */
    private void showCorruptedTip(String fileName) {
        imageView.setVisibility(View.GONE);
        noImagesTextView.setVisibility(View.VISIBLE);
        noImagesTextView.setText(getString(R.string.image_file_corrupted, fileName));
        noImagesTextView.setRotation(getImageRotation());
    }

    /**
     * 根据设置的图片显示方向返回对应的旋转角度
     */
    private float getImageRotation() {
        int orientationIndex = sharedPreferences.getInt("imageOrientation", 0);
        switch (orientationIndex) {
            case 1:
                return 90f;
            case 2:
                return 180f;
            case 3:
                return 270f;
            default:
                return 0f;
        }
    }

    /**
     * 刷新图片列表并展示，由 FTP 传输完成事件延迟触发
     */
    private void refreshAndShowImages() {
        refreshImagePaths();
        if (imagePaths.isEmpty()) {
            showNoImagesTip();
        } else {
            if (currentIndex >= imagePaths.size()) {
                currentIndex = 0;
            }
            showImage(currentIndex);
        }
    }

    /**
     * 注册 FTP 文件传输完成广播接收器
     */
    private void registerFtpReceiver() {
        if (ftpFileReceivedReceiver == null) {
            ftpFileReceivedReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    // 收到传输完成事件：延迟 5 秒刷新，期间有新文件传输则重新计时
                    handler.removeCallbacks(ftpRefreshRunnable);
                    handler.postDelayed(ftpRefreshRunnable, FTP_REFRESH_DELAY_MS);
                }
            };
            IntentFilter filter = new IntentFilter(FtpServerService.ACTION_FILE_RECEIVED);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(ftpFileReceivedReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(ftpFileReceivedReceiver, filter);
            }
        }
    }

    /**
     * 注销 FTP 文件传输完成广播接收器
     */
    private void unregisterFtpReceiver() {
        if (ftpFileReceivedReceiver != null) {
            unregisterReceiver(ftpFileReceivedReceiver);
            ftpFileReceivedReceiver = null;
        }
    }

    private boolean isImageFile(String fileName) {
        String[] imageExtensions = {"jpg", "jpeg", "png", "gif", "bmp"};
        for (String extension : imageExtensions) {
            if (fileName.toLowerCase().endsWith("." + extension)) {
                return true;
            }
        }
        return false;
    }

    private void showImage(int index) {
        if (index >= 0 && index < imagePaths.size()) {
            int orientationIndex = sharedPreferences.getInt("imageOrientation", 0);
            final float rotation;
            switch (orientationIndex) {
                case 1:
                    rotation = 90f;
                    break;
                case 2:
                    rotation = 180f;
                    break;
                case 3:
                    rotation = 270f;
                    break;
                default:
                    rotation = 0f;
                    break;
            }
            
            imageView.setRotation(0);
            imageView.setScaleType(ImageView.ScaleType.FIT_CENTER);
            
            com.bumptech.glide.request.RequestOptions options;
            if (rotation != 0) {
                options = new com.bumptech.glide.request.RequestOptions()
                        .dontAnimate()
                        .skipMemoryCache(false)
                        .transform(new com.bumptech.glide.load.MultiTransformation<>(
                                new com.bumptech.glide.load.resource.bitmap.Rotate((int) rotation),
                                new com.bumptech.glide.load.resource.bitmap.FitCenter()
                        ));
            } else {
                options = new com.bumptech.glide.request.RequestOptions()
                        .dontAnimate()
                        .skipMemoryCache(false)
                        .fitCenter();
            }
            
            // 加载图片前先清除之前的加载，避免快速切换时的问题
            Glide.with(getApplicationContext()).clear(imageView);

            // 开始新一轮加载时先清除上一张的损坏提示
            showImageView();

            final File imageFile = new File(imagePaths.get(index));

            Glide.with(getApplicationContext())
                .load(imageFile)
                .apply(options)
                .listener(new RequestListener<Drawable>() {
                    @Override
                    public boolean onLoadFailed(@Nullable GlideException e, Object model,
                                                Target<Drawable> target, boolean isFirstResource) {
                        Log.e(TAG, "Failed to load image: " + imageFile.getName(), e);
                        showCorruptedTip(imageFile.getName());
                        // 返回 false，交给 Glide 继续处理错误占位图
                        return false;
                    }

                    @Override
                    public boolean onResourceReady(Drawable resource, Object model,
                                                   Target<Drawable> target, DataSource dataSource,
                                                   boolean isFirstResource) {
                        showImageView();
                        return false;
                    }
                })
                .into(imageView);
            
            currentIndex = index;
            
            updateTimePosition();
            preloadNextImage(index);
        }
    }
    
    private void preloadNextImage(int currentIndex) {
        if (imagePaths.size() <= 1) return;
        
        int nextIndex = (currentIndex + 1) % imagePaths.size();
        int orientationIndex = sharedPreferences.getInt("imageOrientation", 0);
        float rotation;
        switch (orientationIndex) {
            case 1:
                rotation = 90f;
                break;
            case 2:
                rotation = 180f;
                break;
            case 3:
                rotation = 270f;
                break;
            default:
                rotation = 0f;
                break;
        }
        
        com.bumptech.glide.request.RequestOptions preloadOptions;
        if (rotation != 0) {
            preloadOptions = new com.bumptech.glide.request.RequestOptions()
                    .transform(new com.bumptech.glide.load.MultiTransformation<>(
                            new com.bumptech.glide.load.resource.bitmap.Rotate((int) rotation),
                            new com.bumptech.glide.load.resource.bitmap.FitCenter()
                    ));
        } else {
            preloadOptions = new com.bumptech.glide.request.RequestOptions()
                    .fitCenter();
        }
        
        Glide.with(getApplicationContext())
            .load(new File(imagePaths.get(nextIndex)))
            .apply(preloadOptions)
            .preload();
    }

    private void showNextImage() {
        if (imagePaths.isEmpty()) {
            showNoImagesTip();
            return;
        }
        currentIndex = (currentIndex + 1) % imagePaths.size();
        showImage(currentIndex);
    }

    private void showPreviousImage() {
        if (imagePaths.isEmpty()) {
            showNoImagesTip();
            return;
        }
        currentIndex = (currentIndex - 1 + imagePaths.size()) % imagePaths.size();
        showImage(currentIndex);
    }

    private void openSettings() {
        Intent intent = new Intent(this, SettingsActivity.class);
        startActivity(intent);
    }

    private void startAutoSwitch() {
        stopAutoSwitch();
        handler.postDelayed(autoSwitchRunnable, (long) autoSwitchDuration * 1000);
    }

    private void stopAutoSwitch() {
        handler.removeCallbacks(autoSwitchRunnable);
    }
    
    private void startFtpServerService() {
        Intent intent = new Intent(this, FtpServerService.class);
        startService(intent);
    }
    
    private void stopFtpServerService() {
        Intent intent = new Intent(this, FtpServerService.class);
        stopService(intent);
    }
    
    private void initLightSensor() {
        sensorManager = (SensorManager) getSystemService(SENSOR_SERVICE);
        if (sensorManager != null) {
            lightSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT);
            if (lightSensor != null) {
                Log.d(TAG, "Light sensor found: " + lightSensor.getName());
            } else {
                Log.w(TAG, "No light sensor available on this device");
                // 在 Android 4.4.2 上仍然允许手动亮度调节
                String message = CompatibilityHelper.isKitKatOrLower() ? 
                    "检测到 Android 4.4.2 设备，无光线传感器，将启用手动亮度调节模式" :
                    "设备无光线传感器，将启用手动亮度调节模式";
                Toast.makeText(this, message, Toast.LENGTH_LONG).show();
            }
        } else {
            Log.e(TAG, "Failed to get SensorManager service");
        }
        
        // 记录设备信息用于调试
        Log.d(TAG, "Device Info: " + CompatibilityHelper.getFriendlyVersionName());
        Log.d(TAG, "Brightness mode: " + CompatibilityHelper.getBrightnessModeDescription());
    }
    
    private void loadAutoBrightnessSettings() {
        boolean oldAutoBrightnessEnabled = autoBrightnessEnabled;
        int oldBrightnessAdjustment = brightnessAdjustment;
        
        autoBrightnessEnabled = sharedPreferences.getBoolean("autoBrightness", false);
        brightnessAdjustment = sharedPreferences.getInt("brightnessAdjustment", 50);
        
        // 如果设置发生了变化，重新注册传感器或应用手动亮度
        if (oldAutoBrightnessEnabled != autoBrightnessEnabled || 
            oldBrightnessAdjustment != brightnessAdjustment) {
            if (autoBrightnessEnabled) {
                // 启用自动亮度模式
                if (lightSensor != null) {
                    registerLightSensor();
                    Log.d(TAG, "Auto brightness enabled with sensor");
                } else {
                    // 设备无传感器，但仍允许手动调节
                    applyManualBrightness();
                    Log.d(TAG, "Auto brightness enabled without sensor, using manual mode");
                    Toast.makeText(this, "设备无光线传感器，启用手动亮度调节模式", Toast.LENGTH_SHORT).show();
                }
            } else {
                // 关闭自动亮度
                unregisterLightSensor();
                // 恢复系统默认亮度
                WindowManager.LayoutParams layoutParams = getWindow().getAttributes();
                layoutParams.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
                getWindow().setAttributes(layoutParams);
                Log.d(TAG, "Brightness control disabled, restored system brightness");
            }
        } else if (autoBrightnessEnabled && lightSensor == null) {
            // 如果已经是自动亮度模式但无传感器，应用手动亮度
            applyManualBrightness();
        }
    }
    
    private void registerLightSensor() {
        if (autoBrightnessEnabled && lightSensor != null && sensorManager != null) {
            boolean registered = sensorManager.registerListener(this, lightSensor, SensorManager.SENSOR_DELAY_NORMAL);
            if (registered) {
                Log.d(TAG, "Light sensor listener registered successfully");
                lastLux = -1; // 重置上次光照值
            } else {
                Log.e(TAG, "Failed to register light sensor listener");
                Toast.makeText(this, "无法注册光线传感器，请检查权限设置", Toast.LENGTH_SHORT).show();
            }
        } else {
            Log.w(TAG, "Cannot register light sensor: enabled=" + autoBrightnessEnabled + 
                  ", lightSensor=" + (lightSensor != null) + ", sensorManager=" + (sensorManager != null));
        }
    }
    
    private void unregisterLightSensor() {
        if (sensorManager != null) {
            sensorManager.unregisterListener(this);
        }
    }
    
    private void registerScreenControlReceiver() {
        if (screenControlReceiver == null) {
            screenControlReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    String action = intent.getAction();
                    Log.d(TAG, "Received screen control broadcast: " + action);
                    
                    if (ScreenControlService.ACTION_KEEP_SCREEN_ON.equals(action)) {
                        setKeepScreenOn(true);
                    } else if (ScreenControlService.ACTION_KEEP_SCREEN_OFF.equals(action)) {
                        setKeepScreenOn(false);
                    }
                }
            };
            
            IntentFilter filter = new IntentFilter();
            filter.addAction(ScreenControlService.ACTION_KEEP_SCREEN_ON);
            filter.addAction(ScreenControlService.ACTION_KEEP_SCREEN_OFF);
            
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(screenControlReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(screenControlReceiver, filter);
            }
        }
    }
    
    private void unregisterScreenControlReceiver() {
        if (screenControlReceiver != null) {
            unregisterReceiver(screenControlReceiver);
            screenControlReceiver = null;
        }
    }
    
    private void setKeepScreenOn(boolean keepOn) {
        boolean oldState = keepScreenOn;
        keepScreenOn = keepOn;
        
        Log.d(TAG, String.format("setKeepScreenOn called - keepOn: %s, oldState: %s", keepOn, oldState));
        
        if (keepOn) {
            // 总是确保 FLAG_KEEP_SCREEN_ON 被设置
            try {
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                if (!oldState) {
                    restoreSavedBrightness();
                    Log.d(TAG, "Screen keep on ENABLED - FLAG_KEEP_SCREEN_ON added, brightness restored");
                } else {
                    Log.d(TAG, "Screen keep on ENABLED - FLAG_KEEP_SCREEN_ON reconfirmed");
                }
            } catch (Exception e) {
                Log.e(TAG, "Error enabling screen keep on", e);
            }
        } else {
            // 总是确保 FLAG_KEEP_SCREEN_ON 被清除，无论 oldState 是什么
            try {
                if (oldState) {
                    saveCurrentBrightness();
                }
                setMinimumBrightness();
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                Log.d(TAG, "Screen keep on DISABLED - FLAG_KEEP_SCREEN_ON cleared, brightness set to minimum, system will control screen timeout");
            } catch (Exception e) {
                Log.e(TAG, "Error disabling screen keep on", e);
                // 即使出错也要确保清除标志
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            }
        }
    }
    
    private void saveCurrentBrightness() {
        try {
            WindowManager.LayoutParams layoutParams = getWindow().getAttributes();
            float currentBrightness = layoutParams.screenBrightness;
            
            // 如果是系统默认亮度，先获取系统亮度值
            if (currentBrightness == WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) {
                android.provider.Settings.System.getInt(getContentResolver(), 
                    android.provider.Settings.System.SCREEN_BRIGHTNESS);
            }
            
            sharedPreferences.edit().putFloat("savedBrightness", currentBrightness).apply();
            Log.d(TAG, "Current brightness saved: " + currentBrightness);
        } catch (Exception e) {
            Log.e(TAG, "Error saving current brightness", e);
        }
    }
    
    private void restoreSavedBrightness() {
        try {
            float savedBrightness = sharedPreferences.getFloat("savedBrightness", -1);
            
            if (savedBrightness != -1) {
                WindowManager.LayoutParams layoutParams = getWindow().getAttributes();
                layoutParams.screenBrightness = savedBrightness;
                getWindow().setAttributes(layoutParams);
                Log.d(TAG, "Brightness restored to: " + savedBrightness);
            } else {
                // 如果没有保存的亮度，恢复系统默认
                WindowManager.LayoutParams layoutParams = getWindow().getAttributes();
                layoutParams.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
                getWindow().setAttributes(layoutParams);
                Log.d(TAG, "Restored system default brightness");
            }
        } catch (Exception e) {
            Log.e(TAG, "Error restoring brightness", e);
        }
    }
    
    private void setMinimumBrightness() {
        try {
            WindowManager.LayoutParams layoutParams = getWindow().getAttributes();
            layoutParams.screenBrightness = 0.01f; // 最低亮度，不要设为0避免完全黑屏
            getWindow().setAttributes(layoutParams);
            Log.d(TAG, "Brightness set to minimum");
        } catch (Exception e) {
            Log.e(TAG, "Error setting minimum brightness", e);
        }
    }
    
    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event.sensor.getType() == Sensor.TYPE_LIGHT) {
            float lux = event.values[0];
            if (lastLux == -1 || Math.abs(lux - lastLux) > 10) {
                lastLux = lux;
                adjustBrightness(lux);
            }
        }
    }
    
    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }
    
    /**
     * 应用手动亮度调节
     * 即使没有光线传感器也能使用滑块调节亮度
     */
    private void applyManualBrightness() {
        if (!autoBrightnessEnabled) {
            return;
        }
        
        try {
            // 将滑块值(0-100)直接映射到亮度值(0.0-1.0)
            float finalBrightness = brightnessAdjustment / 100.0f;
            finalBrightness = Math.max(0.01f, Math.min(1.0f, finalBrightness));
            
            // 应用亮度设置
            WindowManager.LayoutParams layoutParams = getWindow().getAttributes();
            layoutParams.screenBrightness = finalBrightness;
            getWindow().setAttributes(layoutParams);
            
            Log.d(TAG, String.format("Manual Brightness - Adjustment: %d%%, Final: %.2f", 
                    brightnessAdjustment, finalBrightness));
            
        } catch (Exception e) {
            Log.e(TAG, "Error applying manual brightness", e);
        }
    }
    
    private void adjustBrightness(float lux) {
        if (!autoBrightnessEnabled) {
            return;
        }
        
        try {
            float baseBrightness;
            
            // 根据环境光强度计算基础亮度值 (0.0 - 1.0)
            if (lux <= 10) {
                baseBrightness = 0.1f;  // 很暗环境
            } else if (lux <= 100) {
                baseBrightness = 0.1f + (lux - 10) / 90.0f * 0.2f;  // 较暗环境
            } else if (lux <= 1000) {
                baseBrightness = 0.3f + (lux - 100) / 900.0f * 0.3f;  // 正常环境
            } else if (lux <= 10000) {
                baseBrightness = 0.6f + (lux - 1000) / 9000.0f * 0.2f;  // 较亮环境
            } else {
                baseBrightness = 0.8f;  // 很亮环境
            }
            
            // 应用用户设置的亮度微调 (-50% 到 +50%)
            // 将滑块值(0-100)转换为调整比例(-0.5到+0.5)
            float adjustmentRatio = (brightnessAdjustment - 50) / 100.0f;
            
            // 计算最终亮度值，确保在有效范围内
            float finalBrightness = baseBrightness * (1.0f + adjustmentRatio);
            finalBrightness = Math.max(0.01f, Math.min(1.0f, finalBrightness));
            
            // 应用亮度设置
            WindowManager.LayoutParams layoutParams = getWindow().getAttributes();
            layoutParams.screenBrightness = finalBrightness;
            getWindow().setAttributes(layoutParams);
            
            Log.d(TAG, String.format("Lux: %.1f, Base: %.2f, Adjustment: %.2f%%, Final: %.2f", 
                    lux, baseBrightness, adjustmentRatio * 100, finalBrightness));
            
        } catch (Exception e) {
            Log.e(TAG, "Error adjusting brightness", e);
        }
    }

    private class MyGestureListener extends GestureDetector.SimpleOnGestureListener {
        private static final int SWIPE_THRESHOLD = 100;
        private static final int SWIPE_VELOCITY_THRESHOLD = 100;

        @Override
        public boolean onFling(MotionEvent e1, MotionEvent e2, float velocityX, float velocityY) {
            boolean result = false;
            try {
                float diffY = e2.getY() - e1.getY();
                float diffX = e2.getX() - e1.getX();
                if (Math.abs(diffX) > Math.abs(diffY)) {
                    if (Math.abs(diffX) > SWIPE_THRESHOLD && Math.abs(velocityX) > SWIPE_VELOCITY_THRESHOLD) {
                        if (diffX > 0) {
                            showPreviousImage();
                        } else {
                            showNextImage();
                        }
                        result = true;
                    }
                } else {
                    if (Math.abs(diffY) > SWIPE_THRESHOLD && Math.abs(velocityY) > SWIPE_VELOCITY_THRESHOLD) {
                        openSettings();
                        result = true;
                    }
                }
            } catch (Exception exception) {
                Log.e(TAG, "Gesture detection failed", exception);
            }
            return result;
        }
    }
}
