package com.example.dailypic;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.OutputStreamWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import androidx.annotation.Nullable;

public class FtpServerService extends Service {

    private static final String TAG = "FtpServerService";
    private static final int FTP_PORT = 2121;
    public static final String ACTION_FILE_RECEIVED = "com.example.dailypic.ACTION_FILE_RECEIVED";
    /** STOR 传输过程中的临时文件后缀，不在图片扩展名白名单内，界面扫描时天然被排除 */
    public static final String PART_SUFFIX = ".part";
    private ServerSocket serverSocket;
    private ExecutorService executorService;
    private boolean isRunning;

    @Override
    public void onCreate() {
        super.onCreate();
        Log.d(TAG, "=== FtpServerService onCreate called ===");
        startFtpServer();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Log.d(TAG, "=== FtpServerService onStartCommand called ===");
        
        // 创建通知
        Notification notification = createNotification();
        
        // 启动为前台服务
        startForeground(1, notification);
        Log.d(TAG, "=== 服务已设置为前台服务 ===");
        
        if (!isRunning) {
            startFtpServer();
        }
        return START_STICKY;
    }

    private Notification createNotification() {
        // 创建通知渠道（Android 8.0+）
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    "ftp_server_channel", "FTP服务器", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("用于接收图片的FTP服务器服务");
            NotificationManager notificationManager = getSystemService(NotificationManager.class);
            notificationManager.createNotificationChannel(channel);
        }
        
        // 创建通知
        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder = new Notification.Builder(this, "ftp_server_channel");
        } else {
            builder = new Notification.Builder(this);
        }
        
        builder.setContentTitle("FTP服务器")
               .setContentText("FTP服务器正在运行，端口: " + FTP_PORT)
               .setSmallIcon(android.R.drawable.ic_dialog_info)
               .setAutoCancel(false)
               .setOngoing(true);
        
        return builder.build();
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        Log.d(TAG, "=== FtpServerService onDestroy called ===");
        stopFtpServer();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void startFtpServer() {
        Log.d(TAG, "=== 开始启动FTP服务器 ===");
        try {
            // 创建图片存储目录
            File imageDir = new File(getFilesDir(), "images");
            Log.d(TAG, "图片目录路径: " + imageDir.getAbsolutePath());
            if (!imageDir.exists()) {
                Log.d(TAG, "图片目录不存在，正在创建...");
                boolean created = imageDir.mkdirs();
                if (!created) {
                    Log.e(TAG, "=== 创建图片目录失败 ===");
                    isRunning = false;
                    return;
                }
                Log.d(TAG, "图片目录创建成功");
            } else {
                Log.d(TAG, "图片目录已存在");
            }

            // 清理上次异常中断残留的 .part 临时文件
            File[] leftovers = imageDir.listFiles();
            if (leftovers != null) {
                for (File leftover : leftovers) {
                    if (leftover.getName().endsWith(PART_SUFFIX)) {
                        deleteQuietly(leftover);
                    }
                }
            }

            // 创建服务器套接字，绑定到所有网络接口
            Log.d(TAG, "正在创建服务器套接字，端口: " + FTP_PORT);
            serverSocket = new ServerSocket(FTP_PORT);
            Log.d(TAG, "服务器套接字创建成功");
            executorService = Executors.newCachedThreadPool();
            isRunning = true;

            Log.d(TAG, "=== FTP 服务器启动成功 ===");
            Log.d(TAG, "端口: " + FTP_PORT);
            Log.d(TAG, "根目录: " + imageDir.getAbsolutePath());
            Log.d(TAG, "监听地址: 0.0.0.0:" + FTP_PORT);

            // 启动线程监听连接
            Log.d(TAG, "正在启动监听线程...");
            new Thread(() -> {
                Log.d(TAG, "监听线程启动成功，等待客户端连接...");
                while (isRunning) {
                    try {
                        Socket clientSocket = serverSocket.accept();
                        Log.d(TAG, "=== 新客户端连接 ===");
                        Log.d(TAG, "客户端IP: " + clientSocket.getInetAddress());
                        Log.d(TAG, "客户端端口: " + clientSocket.getPort());
                        // 处理客户端连接
                        executorService.execute(new FtpClientHandler(clientSocket, imageDir));
                    } catch (IOException e) {
                        if (isRunning) {
                            Log.e(TAG, "=== 接受客户端连接失败 ===", e);
                        }
                    }
                }
                Log.d(TAG, "监听线程退出");
            }).start();

        } catch (Exception e) {
            Log.e(TAG, "=== FTP 服务器启动失败 ===", e);
            isRunning = false;
        }
    }

    private void stopFtpServer() {
        Log.d(TAG, "=== 开始停止FTP服务器 ===");
        isRunning = false;
        if (serverSocket != null) {
            try {
                serverSocket.close();
                Log.d(TAG, "=== FTP 服务器停止成功 ===");
            } catch (IOException e) {
                Log.e(TAG, "=== FTP 服务器停止失败 ===", e);
            }
        }
        if (executorService != null) {
            executorService.shutdown();
            Log.d(TAG, "线程池已关闭");
        }
        Log.d(TAG, "=== FTP 服务器停止完成 ===");
    }

    /**
     * 删除传输失败的残留临时文件
     */
    private static void deleteQuietly(File file) {
        if (file != null && file.exists() && !file.delete()) {
            Log.w(TAG, "残留临时文件删除失败: " + file.getName());
        }
    }

    /**
     * 广播文件传输完成事件，通知主界面启动延迟刷新
     */
    private void notifyFileReceived() {
        Intent intent = new Intent(ACTION_FILE_RECEIVED);
        intent.setPackage(getPackageName());
        sendBroadcast(intent);
        Log.d(TAG, "已发送文件传输完成广播");
    }

    // FTP客户端处理器
    private class FtpClientHandler implements Runnable {
        private final Socket clientSocket;
        private final File rootDir;
        private File currentDir;
        private PrintWriter commandWriter;
        private BufferedReader commandReader;
        private boolean isAuthenticated;
        private ServerSocket dataServerSocket;
        private static final int DATA_PORT = 2122;

        public FtpClientHandler(Socket clientSocket, File rootDir) {
            this.clientSocket = clientSocket;
            this.rootDir = rootDir;
            this.currentDir = rootDir;
            this.isAuthenticated = false;
        }

        @Override
        public void run() {
            try {
                // 获取输入输出流
                InputStream inputStream = clientSocket.getInputStream();
                OutputStream outputStream = clientSocket.getOutputStream();
                // 使用UTF8编码创建输入流，确保中文命令参数能正确处理
                commandReader = new BufferedReader(new InputStreamReader(inputStream, "UTF-8"));
                // 使用UTF8编码创建输出流
                commandWriter = new PrintWriter(new OutputStreamWriter(outputStream, "UTF-8"), true);

                // 发送欢迎消息
                sendResponse(220, "FTP Server Ready");

                // 处理命令
                String line;
                while ((line = commandReader.readLine()) != null) {
                    Log.d(TAG, "收到命令: " + line);
                    processCommand(line);
                }

            } catch (Exception e) {
                Log.e(TAG, "处理客户端连接失败", e);
            } finally {
                try {
                    if (commandReader != null) commandReader.close();
                    if (commandWriter != null) commandWriter.close();
                    if (clientSocket != null) {
                        String clientAddress = clientSocket.getInetAddress() != null ? 
                                clientSocket.getInetAddress().toString() : "unknown";
                        clientSocket.close();
                        Log.d(TAG, "客户端连接关闭: " + clientAddress);
                    }
                } catch (IOException e) {
                    Log.e(TAG, "关闭客户端连接失败", e);
                }
            }
        }

        private void processCommand(String line) {
            if (line == null || line.isEmpty()) return;

            String[] parts = line.split(" ", 2);
            String command = parts[0].toUpperCase();
            String argument = parts.length > 1 ? parts[1] : "";

            try {
                switch (command) {
                    case "USER":
                        handleUser(argument);
                        break;
                    case "PASS":
                        handlePass();
                        break;
                    case "PWD":
                    case "XPWD":
                        handlePwd();
                        break;
                    case "CWD":
                    case "XCWD":
                        handleCwd(argument);
                        break;
                    case "LIST":
                    case "NLST":
                        handleList(argument);
                        break;
                    case "RETR":
                        handleRetr(argument);
                        break;
                    case "STOR":
                        handleStor(argument);
                        break;
                    case "DELE":
                        handleDele(argument);
                        break;
                    case "MKD":
                        // 禁用新建目录功能
                        sendResponse(550, "Directory creation not allowed");
                        break;
                    case "RMD":
                        // 禁用删除目录功能
                        sendResponse(550, "Directory deletion not allowed");
                        break;
                    case "TYPE":
                        handleType(argument);
                        break;
                    case "PORT":
                        handlePort();
                        break;
                    case "PASV":
                        handlePasv();
                        break;
                    case "FEAT":
                        handleFeat();
                        break;
                    case "UTF8":
                        handleUtf8(argument);
                        break;
                    case "ABOR":
                        handleAbort();
                        break;
                    case "NOOP":
                        handleNoop();
                        break;
                    case "QUIT":
                        handleQuit();
                        return;
                    default:
                        sendResponse(502, "Command not implemented");
                        break;
                }
            } catch (Exception e) {
                Log.e(TAG, "处理命令失败: " + command, e);
                sendResponse(500, "Internal server error");
            }
        }

        private void handleUser(String username) {
            // 支持任意用户名无密码登录
            isAuthenticated = true;
            sendResponse(230, "User logged in, proceed");
        }

        private void handlePass() {
            // 不需要密码，直接认证通过
            if (!isAuthenticated) {
                isAuthenticated = true;
                sendResponse(230, "User logged in, proceed");
            } else {
                sendResponse(230, "User already logged in");
            }
        }

        private void handlePwd() {
            if (!isAuthenticated) {
                sendResponse(530, "Not logged in");
                return;
            }
            String path = currentDir.getAbsolutePath().replace(rootDir.getAbsolutePath(), "/");
            // 确保路径格式正确，避免出现//.这样的格式
            path = path.replaceAll("//+", "/");
            if (path.isEmpty()) {
                path = "/";
            }
            // 返回正确格式的PWD响应
            sendResponse(257, "\"" + path + "\" is the current directory");
        }

        private void handleCwd(String path) {
            if (!isAuthenticated) {
                sendResponse(530, "Not logged in");
                return;
            }

            // 处理特殊路径
            if (path.equals(".")) {
                // 当前目录，不需要更改
                sendResponse(250, "Requested file action okay, completed");
                return;
            } else if (path.equals("..")) {
                // 上级目录
                File parentDir = currentDir.getParentFile();
                if (parentDir != null && parentDir.exists() && parentDir.isDirectory()) {
                    // 确保不会超出根目录
                    if (parentDir.getAbsolutePath().startsWith(rootDir.getAbsolutePath())) {
                        currentDir = parentDir;
                        sendResponse(250, "Requested file action okay, completed");
                    } else {
                        sendResponse(550, "Requested action not taken. Directory not found");
                    }
                } else {
                    sendResponse(550, "Requested action not taken. Directory not found");
                }
                return;
            }

            File newDir;
            if (path.startsWith("/")) {
                // 绝对路径
                newDir = new File(rootDir, path.substring(1));
            } else {
                // 相对路径
                newDir = new File(currentDir, path);
            }

            if (newDir.exists() && newDir.isDirectory()) {
                currentDir = newDir;
                sendResponse(250, "Requested file action okay, completed");
            } else {
                sendResponse(550, "Requested action not taken. Directory not found");
            }
        }

        private void handleList(String path) {
            if (!isAuthenticated) {
                sendResponse(530, "Not logged in");
                return;
            }

            // 简单实现：返回文件列表
            File dir = currentDir;
            if (!path.isEmpty()) {
                if (path.startsWith("/")) {
                    dir = new File(rootDir, path.substring(1));
                } else {
                    dir = new File(currentDir, path);
                }
            }

            if (dir.exists() && dir.isDirectory()) {
                sendResponse(150, "File status okay; about to open data connection");
                
                // 尝试使用数据连接发送列表
                if (dataServerSocket != null) {
                    try {
                        // 等待客户端连接数据端口
                        Socket dataSocket = dataServerSocket.accept();
                        Log.d(TAG, "数据连接已建立: " + dataSocket.getInetAddress());
                        
                        // 准备文件列表
                        StringBuilder list = new StringBuilder();
                        File[] files = dir.listFiles();
                        if (files != null) {
                            for (File file : files) {
                                String type = file.isDirectory() ? "d" : "-";
                                String permissions = "rwxrwxrwx";
                                String size = String.format(Locale.US, "%10d", file.length());
                                String name = file.getName();
                                list.append(type).append(permissions).append(" 1 owner group ").append(size)
                                    .append(" Jan 01 00:00 ").append(name).append("\r\n");
                            }
                        }
                        
                        // 通过数据连接发送列表
                        OutputStream dataOutputStream = dataSocket.getOutputStream();
                        dataOutputStream.write(list.toString().getBytes("UTF-8"));
                        dataOutputStream.flush();
                        dataOutputStream.close();
                        dataSocket.close();
                        dataServerSocket.close();
                        dataServerSocket = null;
                        
                        Log.d(TAG, "文件列表已发送");
                    } catch (IOException e) {
                        Log.e(TAG, "数据连接失败", e);
                        sendResponse(426, "Connection closed; transfer aborted");
                        return;
                    }
                } else {
                    // 如果没有数据连接，使用控制连接作为备选方案
                    try {
                        StringBuilder list = new StringBuilder();
                        File[] files = dir.listFiles();
                        if (files != null) {
                            for (File file : files) {
                                String type = file.isDirectory() ? "d" : "-";
                                String permissions = "rwxrwxrwx";
                                String size = String.format(Locale.US, "%10d", file.length());
                                String name = file.getName();
                                list.append(type).append(permissions).append(" 1 owner group ").append(size)
                                    .append(" Jan 01 00:00 ").append(name).append("\r\n");
                            }
                        }
                        OutputStream outputStream = clientSocket.getOutputStream();
                        outputStream.write(list.toString().getBytes("UTF-8"));
                        outputStream.flush();
                        Thread.sleep(100);
                    } catch (IOException e) {
                        Log.e(TAG, "发送文件列表失败", e);
                        sendResponse(426, "Connection closed; transfer aborted");
                        return;
                    } catch (InterruptedException e) {
                        Log.e(TAG, "线程中断", e);
                    }
                }
                
                sendResponse(226, "Transfer complete");
            } else {
                sendResponse(550, "Requested action not taken. Directory not found");
            }
        }

        private void handleRetr(String filename) {
            if (!isAuthenticated) {
                sendResponse(530, "Not logged in");
                return;
            }

            File file = new File(currentDir, filename);
            if (file.exists() && file.isFile()) {
                sendResponse(150, "File status okay; about to open data connection");
                
                // 尝试使用数据连接发送文件
                if (dataServerSocket != null) {
                    try {
                        Socket dataSocket = dataServerSocket.accept();
                        Log.d(TAG, "数据连接已建立: " + dataSocket.getInetAddress());
                        
                        try (FileInputStream fis = new FileInputStream(file);
                             OutputStream dataOutputStream = dataSocket.getOutputStream()) {
                            byte[] buffer = new byte[1024];
                            int bytesRead;
                            while ((bytesRead = fis.read(buffer)) != -1) {
                                dataOutputStream.write(buffer, 0, bytesRead);
                            }
                            dataOutputStream.flush();
                        }
                        
                        dataSocket.close();
                        dataServerSocket.close();
                        dataServerSocket = null;
                        
                        Log.d(TAG, "文件已发送: " + filename);
                    } catch (IOException e) {
                        Log.e(TAG, "数据连接失败", e);
                        sendResponse(426, "Connection closed; transfer aborted");
                        return;
                    }
                } else {
                    // 如果没有数据连接，使用控制连接作为备选方案
                    try (FileInputStream fis = new FileInputStream(file)) {
                        byte[] buffer = new byte[1024];
                        int bytesRead;
                        while ((bytesRead = fis.read(buffer)) != -1) {
                            clientSocket.getOutputStream().write(buffer, 0, bytesRead);
                        }
                        clientSocket.getOutputStream().flush();
                        Thread.sleep(100);
                    } catch (IOException e) {
                        Log.e(TAG, "发送文件失败", e);
                        sendResponse(426, "Connection closed; transfer aborted");
                        return;
                    } catch (InterruptedException e) {
                        Log.e(TAG, "线程中断", e);
                    }
                }
                
                sendResponse(226, "Transfer complete");
            } else {
                sendResponse(550, "Requested action not taken. File not found");
            }
        }

        private void handleStor(String filename) {
            if (!isAuthenticated) {
                sendResponse(530, "Not logged in");
                return;
            }

            // 先以 .part 临时名落盘，传完再原子改名，避免界面扫描到半写入的文件
            File tempFile = new File(currentDir, filename + PART_SUFFIX);
            File file = new File(currentDir, filename);
            sendResponse(150, "File status okay; about to open data connection");
            
            // 尝试使用数据连接接收文件
            if (dataServerSocket != null) {
                try {
                    Socket dataSocket = dataServerSocket.accept();
                    Log.d(TAG, "数据连接已建立: " + dataSocket.getInetAddress());
                    
                    try (FileOutputStream fos = new FileOutputStream(tempFile);
                         InputStream dataInputStream = dataSocket.getInputStream()) {
                        byte[] buffer = new byte[1024];
                        int bytesRead;
                        while ((bytesRead = dataInputStream.read(buffer)) != -1) {
                            fos.write(buffer, 0, bytesRead);
                        }
                        fos.flush();
                    }
                    
                    dataSocket.close();
                    dataServerSocket.close();
                    dataServerSocket = null;
                    
                    Log.d(TAG, "数据接收完成: " + tempFile.getName() + ", 大小: " + tempFile.length());
                } catch (IOException e) {
                    Log.e(TAG, "数据连接失败", e);
                    deleteQuietly(tempFile);
                    sendResponse(426, "Connection closed; transfer aborted");
                    return;
                }
            } else {
                // 如果没有数据连接，使用控制连接作为备选方案
                try (FileOutputStream fos = new FileOutputStream(tempFile)) {
                    byte[] buffer = new byte[1024];
                    int bytesRead;
                    while ((bytesRead = clientSocket.getInputStream().read(buffer)) != -1) {
                        fos.write(buffer, 0, bytesRead);
                    }
                    fos.flush();
                } catch (IOException e) {
                    Log.e(TAG, "接收文件失败", e);
                    deleteQuietly(tempFile);
                    sendResponse(426, "Connection closed; transfer aborted");
                    return;
                }
            }
            
            // 传输完成后原子改名为正式文件名，界面只会扫描到完整文件
            if (!tempFile.renameTo(file)) {
                Log.e(TAG, "临时文件改名失败: " + tempFile.getName());
                deleteQuietly(tempFile);
                sendResponse(450, "Requested file action not taken. Rename failed");
                return;
            }
            Log.d(TAG, "文件已接收: " + filename + ", 大小: " + file.length());

            sendResponse(226, "Transfer complete");

            // 通知界面有新文件传入，触发延迟刷新
            notifyFileReceived();
        }

        private void handleDele(String filename) {
            if (!isAuthenticated) {
                sendResponse(530, "Not logged in");
                return;
            }

            File file = new File(currentDir, filename);
            if (file.exists() && file.isFile()) {
                if (file.delete()) {
                    sendResponse(250, "Requested file action okay, completed");
                    // 通知界面文件列表已变化，触发延迟刷新
                    notifyFileReceived();
                } else {
                    sendResponse(550, "Requested action not taken. Delete failed");
                }
            } else {
                sendResponse(550, "Requested action not taken. File not found");
            }
        }

        private void handleType(String type) {
            // 支持ASCII和二进制模式
            if (type.equalsIgnoreCase("A")) {
                sendResponse(200, "Type set to A");
            } else {
                sendResponse(200, "Type set to I");
            }
        }

        private void handleUtf8(String argument) {
            // 支持UTF8编码
            if (argument.equalsIgnoreCase("ON")) {
                sendResponse(200, "UTF8 mode enabled");
            } else if (argument.equalsIgnoreCase("OFF")) {
                sendResponse(200, "UTF8 mode disabled");
            } else {
                sendResponse(200, "UTF8 mode is always enabled");
            }
        }

        private void handlePort() {
            // 简单实现：忽略端口设置
            sendResponse(200, "Port command successful");
        }

        private void handlePasv() {
            try {
                // 创建数据连接服务器套接字
                dataServerSocket = new ServerSocket(DATA_PORT);
                // 获取服务器的实际IP地址
                String serverIp = getLocalIpAddress();
                // 计算端口的高位和低位
                int portHigh = DATA_PORT / 256;
                int portLow = DATA_PORT % 256;
                // 返回被动模式地址和端口
                sendResponse(227, "Entering Passive Mode (" + serverIp.replace(".", ",") + "," + portHigh + "," + portLow + ")");
                Log.d(TAG, "被动模式已启用，数据端口: " + DATA_PORT);
            } catch (IOException e) {
                Log.e(TAG, "创建数据连接失败", e);
                sendResponse(425, "Can't open data connection");
            }
        }

        private String getLocalIpAddress() {
            try {
                // 获取所有网络接口
                java.util.Enumeration<java.net.NetworkInterface> interfaces = java.net.NetworkInterface.getNetworkInterfaces();
                while (interfaces.hasMoreElements()) {
                    java.net.NetworkInterface iface = interfaces.nextElement();
                    // 跳过回环接口和虚拟接口
                    if (iface.isLoopback() || !iface.isUp()) {
                        continue;
                    }
                    // 获取接口的所有IP地址
                    java.util.Enumeration<java.net.InetAddress> addresses = iface.getInetAddresses();
                    while (addresses.hasMoreElements()) {
                        java.net.InetAddress addr = addresses.nextElement();
                        // 只返回IPv4地址
                        if (addr instanceof java.net.Inet4Address) {
                            return addr.getHostAddress();
                        }
                    }
                }
                // 如果没有找到合适的IP地址，返回本地回环地址
                return "127.0.0.1";
            } catch (java.net.SocketException e) {
                Log.e(TAG, "获取本地IP地址失败", e);
                return "127.0.0.1";
            }
        }

        private void handleFeat() {
            // 发送服务器支持的特性
            String response = "211-Features:";
            commandWriter.println(response);
            commandWriter.println(" UTF8");
            commandWriter.println(" PASV");
            commandWriter.println(" PORT");
            commandWriter.println(" TYPE");
            commandWriter.println(" LIST");
            commandWriter.println(" RETR");
            commandWriter.println(" STOR");
            commandWriter.println(" DELE");
            commandWriter.println(" MKD");
            commandWriter.println(" RMD");
            commandWriter.println(" PWD");
            commandWriter.println(" CWD");
            commandWriter.println(" NOOP");
            commandWriter.println(" QUIT");
            response = "211 End";
            commandWriter.println(response);
            commandWriter.flush();
            Log.d(TAG, "发送响应: " + response);
        }

        private void handleAbort() {
            // 处理中断命令
            sendResponse(226, "Abort successful");
        }

        private void handleNoop() {
            // 处理无操作命令
            sendResponse(200, "NOOP command successful");
        }

        private void handleQuit() {
            sendResponse(221, "Service closing control connection");
            try {
                clientSocket.close();
            } catch (IOException e) {
                Log.e(TAG, "关闭客户端连接失败", e);
            }
        }

        private void sendResponse(int code, String message) {
            String response = code + " " + message;
            commandWriter.println(response);
            commandWriter.flush();
            Log.d(TAG, "发送响应: " + response);
        }
    }
}
