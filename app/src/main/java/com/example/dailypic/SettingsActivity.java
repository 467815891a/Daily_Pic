package com.example.dailypic;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import com.google.android.material.switchmaterial.SwitchMaterial;

import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.Enumeration;
import java.util.Locale;

public class SettingsActivity extends AppCompatActivity {

    private SwitchMaterial downloadFromServerSwitch;
    private SwitchMaterial receivePassivelySwitch;
    private LinearLayout ftpServerLayout;
    private LinearLayout dailyRefreshTimeLayout;
    private LinearLayout localFtpServerLayout;
    private TextView localFtpServerAddressTextView;
    private EditText ftpAddressEditText;
    private EditText durationEditText;
    private TextView refreshTimeTextView;
    private Spinner orientationSpinner;
    private SwitchMaterial autoStartSwitch;
    private Button syncNowButton;
    private Button findServerButton;
    private SwitchMaterial scheduledScreenOffSwitch;
    private LinearLayout screenOffTimeLayout;
    private TextView screenOffStartTimeTextView;
    private TextView screenOffEndTimeTextView;
    private SwitchMaterial showTimeOnImageSwitch;
    private SwitchMaterial shuffleImagesSwitch;
    private SwitchMaterial rotateDpadSwitch;
    private SwitchMaterial autoBrightnessSwitch;
    private LinearLayout brightnessAdjustmentLayout;
    private SeekBar brightnessAdjustmentSeekBar;
    private TextView brightnessValueTextView;
    private TextView deviceInfoTextView;
    private android.os.Handler previewHandler;
    private Runnable previewRunnable;
    private SharedPreferences sharedPreferences;
    private SharedPreferences.Editor editor;
    private android.content.BroadcastReceiver syncCompleteReceiver;
    private android.content.BroadcastReceiver syncProgressReceiver;
    private String originalSyncButtonText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        // 初始化控件
        downloadFromServerSwitch = findViewById(R.id.downloadFromServerSwitch);
        receivePassivelySwitch = findViewById(R.id.receivePassivelySwitch);
        ftpServerLayout = findViewById(R.id.ftpServerLayout);
        dailyRefreshTimeLayout = findViewById(R.id.dailyRefreshTimeLayout);
        localFtpServerLayout = findViewById(R.id.localFtpServerLayout);
        localFtpServerAddressTextView = findViewById(R.id.localFtpServerAddressTextView);
        ftpAddressEditText = findViewById(R.id.ftpAddressEditText);
        durationEditText = findViewById(R.id.durationEditText);
        refreshTimeTextView = findViewById(R.id.refreshTimeTextView);
        orientationSpinner = findViewById(R.id.orientationSpinner);
        autoStartSwitch = findViewById(R.id.autoStartSwitch);
        syncNowButton = findViewById(R.id.syncNowButton);
        findServerButton = findViewById(R.id.findServerButton);
        scheduledScreenOffSwitch = findViewById(R.id.scheduledScreenOffSwitch);
        screenOffTimeLayout = findViewById(R.id.screenOffTimeLayout);
        screenOffStartTimeTextView = findViewById(R.id.screenOffStartTimeTextView);
        screenOffEndTimeTextView = findViewById(R.id.screenOffEndTimeTextView);
        showTimeOnImageSwitch = findViewById(R.id.showTimeOnImageSwitch);
        shuffleImagesSwitch = findViewById(R.id.shuffleImagesSwitch);
        rotateDpadSwitch = findViewById(R.id.rotateDpadSwitch);
        autoBrightnessSwitch = findViewById(R.id.autoBrightnessSwitch);
        brightnessAdjustmentLayout = findViewById(R.id.brightnessAdjustmentLayout);
        brightnessAdjustmentSeekBar = findViewById(R.id.brightnessAdjustmentSeekBar);
        brightnessValueTextView = findViewById(R.id.brightnessValueTextView);
        deviceInfoTextView = findViewById(R.id.deviceInfoTextView);
        Button saveButton = findViewById(R.id.saveButton);
        Button cancelButton = findViewById(R.id.cancelButton);
        
        // 设置时间选择器点击事件
        refreshTimeTextView.setOnClickListener(v -> showTimePickerDialog(refreshTimeTextView, "08:00"));
        screenOffStartTimeTextView.setOnClickListener(v -> showTimePickerDialog(screenOffStartTimeTextView, "23:00"));
        screenOffEndTimeTextView.setOnClickListener(v -> showTimePickerDialog(screenOffEndTimeTextView, "07:00"));
        
        // 设置亮度调节开关监听器
        autoBrightnessSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            brightnessAdjustmentLayout.setVisibility(isChecked ? View.VISIBLE : View.GONE);
            if (isChecked) {
                // 启用亮度调节时显示提示
                String modeDesc = CompatibilityHelper.getBrightnessModeDescription();
                String message = "已启用" + modeDesc + "，可通过滑块调节画面亮度";
                Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
                // 立即应用当前亮度设置
                previewBrightnessAdjustment();
            } else {
                // 关闭时恢复系统默认亮度
                android.view.WindowManager.LayoutParams layoutParams = getWindow().getAttributes();
                layoutParams.screenBrightness = android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
                getWindow().setAttributes(layoutParams);
                Toast.makeText(this, "已关闭亮度调节，恢复系统默认亮度", Toast.LENGTH_SHORT).show();
            }
        });
        
        // 初始化预览相关变量
        previewHandler = new android.os.Handler();
        previewRunnable = new Runnable() {
            @Override
            public void run() {
                previewBrightnessAdjustment();
            }
        };
        
        // 设置亮度调整滑块监听器
        brightnessAdjustmentSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                // 显示绝对亮度百分比 (0% 到 100%)
                brightnessValueTextView.setText(progress + "%");
                
                // 延迟预览，避免频繁更新
                previewHandler.removeCallbacks(previewRunnable);
                previewHandler.postDelayed(previewRunnable, 300);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                // 立即预览最终效果
                previewBrightnessAdjustment();
            }
        });
        
        // 设置定时熄屏开关监听器
        scheduledScreenOffSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            screenOffTimeLayout.setVisibility(isChecked ? View.VISIBLE : View.GONE);
        });
        
        // 设置图片显示方向下拉选项
        setupOrientationSpinner();
        
        // 添加Spinner键盘导航支持
        addSpinnerKeyboardSupport();
        
        // 设置获取图片方式选择监听器
        setupImageSourceListener();
        
        // 设置本地FTP服务器地址
        setLocalFtpServerAddress();

        // 初始化SharedPreferences
        sharedPreferences = getSharedPreferences("DailyPic", MODE_PRIVATE);
        editor = sharedPreferences.edit();

        // 显示设备兼容性信息
        showDeviceInfo();
        
        // 保存按钮原始文本
        originalSyncButtonText = syncNowButton.getText().toString();
        
        // 初始化同步进度广播接收器
        syncProgressReceiver = new android.content.BroadcastReceiver() {
            @Override
            public void onReceive(android.content.Context context, Intent intent) {
                if (SyncService.ACTION_SYNC_PROGRESS.equals(intent.getAction())) {
                    int progress = intent.getIntExtra(SyncService.EXTRA_PROGRESS, 0);
                    String status = intent.getStringExtra(SyncService.EXTRA_STATUS);
                    updateSyncButton(progress, status);
                }
            }
        };
        
        // 初始化同步完成广播接收器
        syncCompleteReceiver = new android.content.BroadcastReceiver() {
            @Override
            public void onReceive(android.content.Context context, Intent intent) {
                if (SyncService.ACTION_SYNC_COMPLETED.equals(intent.getAction())) {
                    // 同步完成，恢复同步按钮的可点击状态和原始文本
                    syncNowButton.setEnabled(true);
                    syncNowButton.setText(originalSyncButtonText);
                }
            }
        };
        
        // 注册广播接收器
        IntentFilter progressFilter = new IntentFilter(SyncService.ACTION_SYNC_PROGRESS);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(syncProgressReceiver, progressFilter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(syncProgressReceiver, progressFilter);
        }
        
        IntentFilter filter = new IntentFilter(SyncService.ACTION_SYNC_COMPLETED);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(syncCompleteReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(syncCompleteReceiver, filter);
        }

        // 加载保存的设置
        loadSettings();

        // 刷新FTP服务器状态，确保反映真实状态
        refreshFtpServerStatus();

        // 设置按钮点击事件
        syncNowButton.setOnClickListener(v -> startSync());
        findServerButton.setOnClickListener(v -> findLocalFtpServers());
        saveButton.setOnClickListener(v -> saveSettingsAndFinish());
        cancelButton.setOnClickListener(v -> finish());
    }

    private void loadSettings() {
        // 加载FTP服务器地址
        String ftpAddress = sharedPreferences.getString("ftpAddress", "");
        // 移除所有空格
        ftpAddress = ftpAddress.replaceAll("\\s+", "");
        // 移除重复的前缀，确保只显示一个ftp://前缀
        while (ftpAddress.startsWith("ftp://ftp://")) {
            ftpAddress = ftpAddress.substring(6); // 移除重复的前缀
        }
        // 移除开头的ftp://前缀，因为UI上已经固定显示了一个
        if (ftpAddress.startsWith("ftp://")) {
            ftpAddress = ftpAddress.substring(6);
        }
        ftpAddressEditText.setText(ftpAddress);

        // 加载自动切换时长
        int duration = sharedPreferences.getInt("autoSwitchDuration", 30);
        durationEditText.setText(String.valueOf(duration));

        // 加载每天刷新时间
        String refreshTime = sharedPreferences.getString("dailyRefreshTime", "08:00");
        refreshTimeTextView.setText(refreshTime);

        // 加载获取图片方式设置
        boolean downloadFromServer = sharedPreferences.getBoolean("downloadFromServer", true); // 默认主动从服务器下载
        boolean receivePassively = sharedPreferences.getBoolean("receivePassively", false); // 默认不启用被动接收
        downloadFromServerSwitch.setChecked(downloadFromServer);
        receivePassivelySwitch.setChecked(receivePassively);
        updateLayoutVisibility();

        // 加载图片显示方向设置
        int orientationIndex = sharedPreferences.getInt("imageOrientation", 0); // 0: 跟随设备
        orientationSpinner.setSelection(orientationIndex);

        // 加载开机自启设置
        boolean autoStart = sharedPreferences.getBoolean("autoStart", false);
        autoStartSwitch.setChecked(autoStart);
        
        // 加载定时熄屏设置
        boolean scheduledScreenOff = sharedPreferences.getBoolean("scheduledScreenOff", false);
        scheduledScreenOffSwitch.setChecked(scheduledScreenOff);
        screenOffTimeLayout.setVisibility(scheduledScreenOff ? View.VISIBLE : View.GONE);
        
        String screenOffStartTime = sharedPreferences.getString("screenOffStartTime", "23:00");
        String screenOffEndTime = sharedPreferences.getString("screenOffEndTime", "07:00");
        screenOffStartTimeTextView.setText(screenOffStartTime);
        screenOffEndTimeTextView.setText(screenOffEndTime);
        
        // 加载图片右上角显示时间设置
        boolean showTimeOnImage = sharedPreferences.getBoolean("showTimeOnImage", false);
        showTimeOnImageSwitch.setChecked(showTimeOnImage);
        
        // 加载图片乱序展示设置
        boolean shuffleImages = sharedPreferences.getBoolean("shuffleImages", false);
        shuffleImagesSwitch.setChecked(shuffleImages);
        
        // 加载方向键功能随显示方向旋转设置
        boolean rotateDpad = sharedPreferences.getBoolean("rotateDpad", false);
        rotateDpadSwitch.setChecked(rotateDpad);
        
        // 加载亮度调节设置
        boolean brightnessControlEnabled = sharedPreferences.getBoolean("autoBrightness", false);
        autoBrightnessSwitch.setChecked(brightnessControlEnabled);
        brightnessAdjustmentLayout.setVisibility(brightnessControlEnabled ? View.VISIBLE : View.GONE);
        int brightnessAdjustment = sharedPreferences.getInt("brightnessAdjustment", 50);
        brightnessAdjustmentSeekBar.setProgress(brightnessAdjustment);
        brightnessValueTextView.setText(brightnessAdjustment + "%");
    }

    private void saveSettings() {
        // 保存获取图片方式设置
        boolean downloadFromServer = downloadFromServerSwitch.isChecked();
        boolean receivePassively = receivePassivelySwitch.isChecked();
        editor.putBoolean("downloadFromServer", downloadFromServer);
        editor.putBoolean("receivePassively", receivePassively);

        // 保存FTP服务器地址
        String ftpAddress = ftpAddressEditText.getText().toString().trim();
        // 移除所有空格
        ftpAddress = ftpAddress.replaceAll("\\s+", "");
        // 移除重复的前缀
        while (ftpAddress.startsWith("ftp://ftp://")) {
            ftpAddress = ftpAddress.substring(6); // 移除重复的前缀
        }
        // 确保添加 ftp:// 前缀
        if (!ftpAddress.isEmpty() && !ftpAddress.startsWith("ftp://") && !ftpAddress.startsWith("http://") && !ftpAddress.startsWith("https://")) {
            ftpAddress = "ftp://" + ftpAddress;
        }
        editor.putString("ftpAddress", ftpAddress);

        // 保存自动切换时长
        String durationStr = durationEditText.getText().toString().trim();
        int duration = 30; // 默认30秒
        if (!durationStr.isEmpty()) {
            try {
                int parsedDuration = Integer.parseInt(durationStr);
                duration = parsedDuration < 1 ? 30 : parsedDuration;
            } catch (NumberFormatException e) {
                // 保持默认值30
            }
        }
        editor.putInt("autoSwitchDuration", duration);

        // 保存每天刷新时间
        String refreshTime = refreshTimeTextView.getText().toString().trim();
        if (refreshTime.isEmpty()) {
            refreshTime = "08:00"; // 默认8:00
        }
        editor.putString("dailyRefreshTime", refreshTime);

        // 保存图片显示方向设置
        int orientationIndex = orientationSpinner.getSelectedItemPosition();
        editor.putInt("imageOrientation", orientationIndex);

        // 保存开机自启设置
        editor.putBoolean("autoStart", autoStartSwitch.isChecked());
        
        // 保存图片右上角显示时间设置
        editor.putBoolean("showTimeOnImage", showTimeOnImageSwitch.isChecked());
        
        // 保存图片乱序展示设置
        editor.putBoolean("shuffleImages", shuffleImagesSwitch.isChecked());
        
        // 保存方向键功能随显示方向旋转设置
        editor.putBoolean("rotateDpad", rotateDpadSwitch.isChecked());
        
        // 保存亮度调节设置
        editor.putBoolean("autoBrightness", autoBrightnessSwitch.isChecked());
        editor.putInt("brightnessAdjustment", brightnessAdjustmentSeekBar.getProgress());
        
        // 保存定时熄屏设置
        boolean scheduledScreenOff = scheduledScreenOffSwitch.isChecked();
        editor.putBoolean("scheduledScreenOff", scheduledScreenOff);
        String screenOffStartTime = screenOffStartTimeTextView.getText().toString().trim();
        String screenOffEndTime = screenOffEndTimeTextView.getText().toString().trim();
        if (screenOffStartTime.isEmpty()) {
            screenOffStartTime = "23:00";
        }
        if (screenOffEndTime.isEmpty()) {
            screenOffEndTime = "07:00";
        }
        editor.putString("screenOffStartTime", screenOffStartTime);
        editor.putString("screenOffEndTime", screenOffEndTime);

        // 提交保存
        editor.apply();

        // 更新定时同步闹钟
        if (downloadFromServer) {
            AlarmManagerHelper.setDailySyncAlarm(this);
        } else {
            AlarmManagerHelper.cancelDailySyncAlarm(this);
        }
        
        // 更新定时熄屏闹钟
        if (scheduledScreenOff) {
            AlarmManagerHelper.setScreenOffAlarms(this, screenOffStartTime, screenOffEndTime);
        } else {
            AlarmManagerHelper.cancelScreenOffAlarms(this);
        }

        Toast.makeText(this, R.string.settings_saved, Toast.LENGTH_SHORT).show();
        // 不立即finish()，因为startSync方法会调用此方法
    }
    
    private void showTimePickerDialog(TextView targetTextView, String defaultTime) {
        // 获取当前设置的时间
        String currentTime = targetTextView.getText().toString().trim();
        if (currentTime.isEmpty()) {
            currentTime = defaultTime;
        }
        int hour = 0;
        int minute = 0;
        
        try {
            String[] timeParts = currentTime.split(":");
            if (timeParts.length == 2) {
                hour = Integer.parseInt(timeParts[0]);
                minute = Integer.parseInt(timeParts[1]);
            }
        } catch (Exception e) {
            try {
                String[] timeParts = defaultTime.split(":");
                if (timeParts.length == 2) {
                    hour = Integer.parseInt(timeParts[0]);
                    minute = Integer.parseInt(timeParts[1]);
                }
            } catch (Exception e2) {
                // 保持初始值 0:0
            }
        }
        
        // 创建时间选择器对话框
        android.app.TimePickerDialog timePickerDialog = new android.app.TimePickerDialog(
                this,
                (view, selectedHour, selectedMinute) -> {
                    // 格式化时间字符串
                    String formattedTime = String.format(Locale.US, "%02d:%02d", selectedHour, selectedMinute);
                    targetTextView.setText(formattedTime);
                },
                hour, minute, true // true表示24小时制
        );
        
        // 显示时间选择器对话框
        timePickerDialog.show();
    }
    
    private void setupImageSourceListener() {
        // 监听主动从服务器下载开关
        downloadFromServerSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            updateLayoutVisibility();
        });
        
        // 监听被动接收图片开关
        receivePassivelySwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            updateLayoutVisibility();
        });
    }
    
    private void updateLayoutVisibility() {
        // 根据主动从服务器下载开关状态控制相关布局可见性
        if (downloadFromServerSwitch.isChecked()) {
            ftpServerLayout.setVisibility(View.VISIBLE);
            dailyRefreshTimeLayout.setVisibility(View.VISIBLE);
            
            // 显示时允许获取焦点
            findServerButton.setFocusable(true);
            findServerButton.setFocusableInTouchMode(true);
            ftpAddressEditText.setFocusable(true);
            ftpAddressEditText.setFocusableInTouchMode(true);
            syncNowButton.setFocusable(true);
            syncNowButton.setFocusableInTouchMode(true);
            refreshTimeTextView.setFocusable(true);
            refreshTimeTextView.setFocusableInTouchMode(true);
            
            // 恢复完整的焦点链
            downloadFromServerSwitch.setNextFocusDownId(R.id.findServerButton);
            findServerButton.setNextFocusUpId(R.id.downloadFromServerSwitch);
            findServerButton.setNextFocusDownId(R.id.ftpAddressEditText);
            ftpAddressEditText.setNextFocusUpId(R.id.findServerButton);
            ftpAddressEditText.setNextFocusDownId(R.id.syncNowButton);
            syncNowButton.setNextFocusUpId(R.id.ftpAddressEditText);
            syncNowButton.setNextFocusDownId(R.id.refreshTimeTextView);
            refreshTimeTextView.setNextFocusUpId(R.id.syncNowButton);
            refreshTimeTextView.setNextFocusDownId(R.id.receivePassivelySwitch);
            receivePassivelySwitch.setNextFocusUpId(R.id.refreshTimeTextView);
        } else {
            ftpServerLayout.setVisibility(View.GONE);
            dailyRefreshTimeLayout.setVisibility(View.GONE);
            
            // 隐藏时禁止获取焦点
            findServerButton.setFocusable(false);
            findServerButton.setFocusableInTouchMode(false);
            ftpAddressEditText.setFocusable(false);
            ftpAddressEditText.setFocusableInTouchMode(false);
            syncNowButton.setFocusable(false);
            syncNowButton.setFocusableInTouchMode(false);
            refreshTimeTextView.setFocusable(false);
            refreshTimeTextView.setFocusableInTouchMode(false);
            
            // 跳过隐藏的控件，直接连接上下相邻的控件
            downloadFromServerSwitch.setNextFocusDownId(R.id.receivePassivelySwitch);
            receivePassivelySwitch.setNextFocusUpId(R.id.downloadFromServerSwitch);
        }
        
        // 根据被动接收图片开关状态控制本地FTP服务器布局可见性
        if (receivePassivelySwitch.isChecked()) {
            localFtpServerLayout.setVisibility(View.VISIBLE);
        } else {
            localFtpServerLayout.setVisibility(View.GONE);
        }
        
        // 刷新FTP服务器状态，确保反映真实状态
        refreshFtpServerStatus();
    }
    


    private void refreshFtpServerStatus() {
        // 检查被动接收图片开关状态
        boolean isPassiveMode = receivePassivelySwitch.isChecked();
        if (isPassiveMode) {
            // 被动接收模式下，尝试启动FTP服务器服务
            startFtpServerService();
        } else {
            // 被动接收模式关闭时，停止FTP服务器服务
            stopFtpServerService();
        }
    }
    
    private void setLocalFtpServerAddress() {
        String localIp = getLocalIpAddress();
        String localFtpAddress = "ftp://" + localIp + ":2121";
        localFtpServerAddressTextView.setText(localFtpAddress);
    }
    
    private String getLocalIpAddress() {
        try {
            for (Enumeration<NetworkInterface> en = NetworkInterface.getNetworkInterfaces(); en.hasMoreElements();) {
                NetworkInterface intf = en.nextElement();
                for (Enumeration<InetAddress> enumIpAddr = intf.getInetAddresses(); enumIpAddr.hasMoreElements();) {
                    InetAddress inetAddress = enumIpAddr.nextElement();
                    if (!inetAddress.isLoopbackAddress() && !inetAddress.isLinkLocalAddress() && inetAddress.isSiteLocalAddress()) {
                        return inetAddress.getHostAddress();
                    }
                }
            }
        } catch (SocketException e) {
            Log.e("SettingsActivity", "Error getting local IP address", e);
        }
        return "127.0.0.1";
    }
    
    private void setupOrientationSpinner() {
        // 创建方向选项列表
        String[] orientationOptions = {
            getString(R.string.orientation_default),
            getString(R.string.orientation_rotate_90),
            getString(R.string.orientation_rotate_180),
            getString(R.string.orientation_rotate_270)
        };
        
        // 创建适配器
        ArrayAdapter<String> adapter = new ArrayAdapter<>
                (this,
                android.R.layout.simple_spinner_item,
                orientationOptions
        );
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        
        // 设置适配器
        orientationSpinner.setAdapter(adapter);
    }
    
    private void saveSettingsAndFinish() {
        saveSettings();
        // 刷新FTP服务器状态，确保反映真实状态
        refreshFtpServerStatus();
        // 返回主界面
        finish();
    }
    
    private void startFtpServerService() {
        Intent intent = new Intent(this, FtpServerService.class);
        Log.d("SettingsActivity", "=== 发送启动服务意图 ===");
        startService(intent);
        Log.d("SettingsActivity", "=== 启动服务意图发送成功 ===");
    }
    
    private void stopFtpServerService() {
        Intent intent = new Intent(this, FtpServerService.class);
        Log.d("SettingsActivity", "=== 发送停止服务意图 ===");
        stopService(intent);
        Log.d("SettingsActivity", "=== 停止服务意图发送成功 ===");
    }

    private void updateSyncButton(int progress, String status) {
        runOnUiThread(() -> {
            String buttonText = "进度" + progress + "%...";
            syncNowButton.setText(buttonText);
        });
    }

    private void startSync() {
        // 禁用同步按钮，防止重复点击
        syncNowButton.setEnabled(false);
        syncNowButton.setText("进度0%...");
        // 先保存设置，再启动同步服务
        saveSettings();
        // 启动同步服务
        Intent intent = new Intent(this, SyncService.class);
        intent.putExtra("manualSync", true);
        startService(intent);
        Toast.makeText(this, R.string.sync_started, Toast.LENGTH_SHORT).show();
    }
    
    private void findLocalFtpServers() {
        // 显示搜索提示
        Toast.makeText(this, R.string.searching_ftp_servers, Toast.LENGTH_SHORT).show();
        
        // 禁用按钮，防止重复点击
        findServerButton.setEnabled(false);
        
        // 在后台线程中执行搜索
        new Thread(() -> {
            try {
                // 获取本地IP地址
                String localIp = getLocalIpAddress();
                if (localIp.equals("127.0.0.1")) {
                    runOnUiThread(() -> {
                        Toast.makeText(SettingsActivity.this, R.string.cannot_get_local_ip, Toast.LENGTH_SHORT).show();
                        // 恢复按钮状态
                        findServerButton.setEnabled(true);
                    });
                    return;
                }
                
                // 获取局域网网段
                String[] ipParts = localIp.split("\\.");
                String networkPrefix = ipParts[0] + "." + ipParts[1] + "." + ipParts[2] + ".";
                
                // 搜索局域网内的IP地址
                for (int i = 1; i < 255; i++) {
                    final String targetIp = networkPrefix + i;
                    // 跳过本地IP
                    if (targetIp.equals(localIp)) {
                        continue;
                    }
                    
                    try {
                        // 尝试连接21端口
                        java.net.Socket socket = new java.net.Socket();
                        socket.connect(new java.net.InetSocketAddress(targetIp, 21), 100);
                        socket.close();
                        
                        // 找到FTP服务器，更新UI
                        runOnUiThread(() -> {
                            ftpAddressEditText.setText(targetIp);
                            Toast.makeText(SettingsActivity.this, String.format(getString(R.string.ftp_server_found), targetIp), Toast.LENGTH_SHORT).show();
                            // 恢复按钮状态
                            findServerButton.setEnabled(true);
                        });
                        return; // 找到一个就返回
                    } catch (Exception e) {
                        // 连接失败，继续尝试下一个IP
                    }
                }
                
                // 没有找到FTP服务器
                runOnUiThread(() -> {
                    Toast.makeText(SettingsActivity.this, R.string.ftp_server_not_found, Toast.LENGTH_SHORT).show();
                    // 恢复按钮状态
                    findServerButton.setEnabled(true);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    Toast.makeText(SettingsActivity.this, String.format(getString(R.string.search_failed), e.getMessage()), Toast.LENGTH_SHORT).show();
                    // 恢复按钮状态
                    findServerButton.setEnabled(true);
                });
            }
        }).start();
    }
    
    /**
     * 预览亮度调节效果
     * 在设置界面实时显示亮度调节的效果
     */
    private void previewBrightnessAdjustment() {
        if (!autoBrightnessSwitch.isChecked()) {
            return;
        }
        
        try {
            int progress = brightnessAdjustmentSeekBar.getProgress();
            // 将滑块值(0-100)直接映射到亮度值(0.0-1.0)
            float previewBrightness = progress / 100.0f;
            previewBrightness = Math.max(0.01f, Math.min(1.0f, previewBrightness));
            
            // 应用预览亮度到当前窗口
            android.view.WindowManager.LayoutParams layoutParams = getWindow().getAttributes();
            layoutParams.screenBrightness = previewBrightness;
            getWindow().setAttributes(layoutParams);
            
            Log.d("SettingsActivity", String.format("Preview brightness: %.2f (progress: %d)", 
                    previewBrightness, progress));
            
        } catch (Exception e) {
            Log.e("SettingsActivity", "Error previewing brightness adjustment", e);
        }
    }
    
    /**
     * 显示设备兼容性信息
     */
    private void showDeviceInfo() {
        try {
            String deviceInfo = String.format("设备: %s\nAndroid 版本: %s\n亮度模式: %s\n传感器支持: %s",
                android.os.Build.MODEL,
                CompatibilityHelper.getFriendlyVersionName(),
                CompatibilityHelper.getBrightnessModeDescription(),
                CompatibilityHelper.isLightSensorSupported(this) ? "是" : "否");
            
            deviceInfoTextView.setText(deviceInfo);
            deviceInfoTextView.setVisibility(View.VISIBLE);
            
            Log.d("SettingsActivity", "Device compatibility info: " + deviceInfo);
        } catch (Exception e) {
            Log.e("SettingsActivity", "Error showing device info", e);
        }
    }
    
    /**
     * 为Spinner添加键盘导航支持
     * 解决方向键无法选中下拉选项的问题
     */
    private void addSpinnerKeyboardSupport() {
        // 设置焦点变化监听器
        orientationSpinner.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                if (hasFocus) {
                    // 获得焦点时，添加键盘监听
                    v.setOnKeyListener(new View.OnKeyListener() {
                        @Override
                        public boolean onKey(View view, int keyCode, android.view.KeyEvent event) {
                            // 只处理按键按下事件
                            if (event.getAction() == android.view.KeyEvent.ACTION_DOWN) {
                                switch (keyCode) {
                                    case android.view.KeyEvent.KEYCODE_DPAD_CENTER:
                                    case android.view.KeyEvent.KEYCODE_ENTER:
                                    case android.view.KeyEvent.KEYCODE_SPACE:
                                        // 触发Spinner下拉
                                        orientationSpinner.performClick();
                                        return true;
                                }
                            }
                            return false;
                        }
                    });
                }
            }
        });
        
        // 设置触摸监听器，改善触控体验
        orientationSpinner.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, android.view.MotionEvent event) {
                if (event.getAction() == android.view.MotionEvent.ACTION_UP) {
                    // 触摸抬起时触发下拉
                    v.performClick();
                    return true;
                }
                return false;
            }
        });
    }
    
    @Override
    protected void onDestroy() {
        super.onDestroy();
        // 注销广播接收器
        if (syncProgressReceiver != null) {
            unregisterReceiver(syncProgressReceiver);
        }
        if (syncCompleteReceiver != null) {
            unregisterReceiver(syncCompleteReceiver);
        }
        
        // 清理预览资源
        if (previewHandler != null) {
            previewHandler.removeCallbacks(previewRunnable);
        }
    }
}
