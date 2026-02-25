package com.example.dailypic;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.AsyncTask;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import org.apache.commons.net.ftp.FTP;
import org.apache.commons.net.ftp.FTPClient;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

public class SyncService extends Service {

    private SharedPreferences sharedPreferences;
    private File imageDir;

    private static final String CHANNEL_ID = "SyncServiceChannel";
    private static final int NOTIFICATION_ID = 1;
    public static final String ACTION_SYNC_PROGRESS = "com.example.dailypic.SYNC_PROGRESS";
    public static final String ACTION_SYNC_COMPLETED = "com.example.dailypic.SYNC_COMPLETED";
    public static final String EXTRA_PROGRESS = "progress";
    public static final String EXTRA_STATUS = "status";

    @Override
    public void onCreate() {
        super.onCreate();
        sharedPreferences = getSharedPreferences("DailyPic", MODE_PRIVATE);
        imageDir = new File(getFilesDir(), "images");
        if (!imageDir.exists()) {
            boolean created = imageDir.mkdirs();
            if (!created) {
                Log.e("SyncService", "Failed to create image directory");
            }
        }
        createNotificationChannel();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "同步服务",
                    NotificationManager.IMPORTANCE_LOW
            );
            channel.setDescription("用于后台同步图片");
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    private void startForegroundService() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification notification = new NotificationCompat.Builder(this, CHANNEL_ID)
                    .setContentTitle("每日精选图片")
                    .setContentText("正在同步图片...")
                    .setSmallIcon(android.R.drawable.ic_menu_gallery)
                    .setPriority(NotificationCompat.PRIORITY_LOW)
                    .build();
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        boolean manualSync = false;
        if (intent != null) {
            manualSync = intent.getBooleanExtra("manualSync", false);
        }

        startForegroundService();
        new SyncTask(manualSync).execute();

        return START_NOT_STICKY;
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private class SyncTask extends AsyncTask<Void, Void, Integer> {

        private final boolean manualSync;

        public SyncTask(boolean manualSync) {
            this.manualSync = manualSync;
        }

        @Override
        protected Integer doInBackground(Void... voids) {
            return syncImages();
        }

        @Override
        protected void onPostExecute(Integer successCount) {
            if (manualSync) {
                if (successCount > 0) {
                    Toast.makeText(SyncService.this, "已同步" + successCount + "张图片", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(SyncService.this, R.string.sync_failed, Toast.LENGTH_SHORT).show();
                }
                Intent intent = new Intent(ACTION_SYNC_COMPLETED);
                sendBroadcast(intent);
            }
            
            AlarmManagerHelper.setDailySyncAlarm(SyncService.this);
            
            stopSelf();
        }
    }

    private void sendProgressUpdate(int progress, String status) {
        Intent intent = new Intent(ACTION_SYNC_PROGRESS);
        intent.putExtra(EXTRA_PROGRESS, progress);
        intent.putExtra(EXTRA_STATUS, status);
        sendBroadcast(intent);
    }

    private int syncImages() {
        String ftpAddress = sharedPreferences.getString("ftpAddress", "");
        if (ftpAddress.isEmpty()) {
            Log.e("SyncService", "FTP地址为空");
            sendProgressUpdate(0, "FTP地址为空");
            return 0;
        }

        sendProgressUpdate(5, "正在连接FTP服务器...");

        FTPClient ftpClient = new FTPClient();
        try {
            String[] parts = ftpAddress.replace("ftp://", "").split("/");
            String serverInfo = parts[0];
            String path = parts.length > 1 ? "/" + String.join("/", java.util.Arrays.copyOfRange(parts, 1, parts.length)) : "/";

            String[] serverParts = serverInfo.split("@");
            String credentials = serverParts.length > 1 ? serverParts[0] : "";
            String server = serverParts.length > 1 ? serverParts[1] : serverParts[0];

            String[] serverHostParts = server.split(":");
            String host = serverHostParts[0];
            int port = serverHostParts.length > 1 ? Integer.parseInt(serverHostParts[1]) : 21;

            String[] credentialParts = credentials.split(":");
            String username = credentialParts.length > 1 ? credentialParts[0] : "anonymous";
            String password = credentialParts.length > 1 ? credentialParts[1] : "";

            ftpClient.connect(host, port);

            sendProgressUpdate(15, "正在登录...");
            boolean loginSuccess = ftpClient.login(username, password);

            if (!loginSuccess) {
                Log.e("SyncService", "登录失败，响应码: " + ftpClient.getReplyCode() + ", 响应消息: " + ftpClient.getReplyString());
                sendProgressUpdate(0, "登录失败");
                return 0;
            }

            sendProgressUpdate(20, "准备同步...");
            if (imageDir.exists()) {
                File[] files = imageDir.listFiles();
                if (files != null) {
                    for (File file : files) {
                        if (isImageFile(file.getName())) {
                            if (!file.delete()) {
                                Log.e("SyncService", "删除现有图片失败: " + file.getName());
                            }
                        }
                    }
                }
            }

            ftpClient.enterLocalPassiveMode();
            ftpClient.setFileType(FTP.BINARY_FILE_TYPE);

            boolean changeDirSuccess = ftpClient.changeWorkingDirectory(path);
            if (!changeDirSuccess) {
                Log.e("SyncService", "切换路径失败，响应码: " + ftpClient.getReplyCode() + ", 响应消息: " + ftpClient.getReplyString());
            }

            sendProgressUpdate(25, "获取文件列表...");
            List<String> imageFiles = getImageFilesFromFtp(ftpClient);

            if (imageFiles.isEmpty()) {
                sendProgressUpdate(100, "未找到图片");
            }

            int successCount = 0;
            int failCount = 0;
            int totalFiles = imageFiles.size();
            for (int i = 0; i < imageFiles.size(); i++) {
                String fileName = imageFiles.get(i);
                int progress = 30 + (i * 60) / totalFiles;
                sendProgressUpdate(progress, "下载中 " + (i + 1) + "/" + totalFiles);
                try {
                    boolean downloadSuccess = downloadImageFromFtp(ftpClient, fileName);
                    if (downloadSuccess) {
                        successCount++;
                    } else {
                        failCount++;
                        Log.e("SyncService", "下载失败: " + fileName);
                    }
                } catch (Exception e) {
                    failCount++;
                    Log.e("SyncService", "下载异常: " + fileName, e);
                }
            }
            sendProgressUpdate(95, "完成下载");

            ftpClient.logout();
            ftpClient.disconnect();

            sendProgressUpdate(100, "同步完成");
            return successCount;
        } catch (Exception e) {
            Log.e("SyncService", "同步失败", e);
            sendProgressUpdate(0, "同步失败: " + e.getMessage());
            try {
                if (ftpClient.isConnected()) {
                    ftpClient.disconnect();
                }
            } catch (IOException ex) {
                Log.e("SyncService", "断开连接失败", ex);
            }
            return 0;
        }
    }

    private List<String> getImageFilesFromFtp(FTPClient ftpClient) throws IOException {
        List<String> imageFiles = new ArrayList<>();
        String[] files = ftpClient.listNames();
        if (files != null) {
            for (String file : files) {
                if (isImageFile(file)) {
                    imageFiles.add(file);
                }
            }
        }
        return imageFiles;
    }

    private boolean isImageFile(String fileName) {
        if (fileName == null) {
            return false;
        }
        String[] imageExtensions = {"jpg", "jpeg", "png", "gif", "bmp"};
        for (String extension : imageExtensions) {
            if (fileName.toLowerCase().endsWith("." + extension)) {
                return true;
            }
        }
        return false;
    }

    private boolean downloadImageFromFtp(FTPClient ftpClient, String fileName) throws IOException {
        File outputFile = new File(imageDir, fileName);
        
        try (OutputStream outputStream = new FileOutputStream(outputFile)) {
            boolean success = ftpClient.retrieveFile(fileName, outputStream);
            
            if (success) {
                return true;
            } else {
                Log.e("SyncService", "文件下载失败: " + fileName);
                if (outputFile.exists()) {
                    outputFile.delete();
                }
                return false;
            }
        } catch (Exception e) {
            if (outputFile.exists()) {
                outputFile.delete();
            }
            throw e;
        }
    }
}
