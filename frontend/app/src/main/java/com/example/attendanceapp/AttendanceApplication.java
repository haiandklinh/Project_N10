package com.example.attendanceapp;

import android.app.Application;
import android.content.SharedPreferences;

import com.example.attendanceapp.core.notification.NotificationSyncReceiver;
import com.example.attendanceapp.core.notification.SystemNotificationHelper;
import com.example.attendanceapp.core.utils.CloudImageUploader;
import com.example.attendanceapp.data.local.TokenManager;

import javax.inject.Inject;

import dagger.hilt.android.HiltAndroidApp;
import okhttp3.OkHttpClient;

@HiltAndroidApp
public class AttendanceApplication extends Application {

    @Inject
    TokenManager tokenManager;

    @Inject
    OkHttpClient okHttpClient;

    @Override
    public void onCreate() {
        super.onCreate();

        // 0. Kết nối JWT & OkHttpClient cho tiện ích upload ảnh đại diện (F6)
        CloudImageUploader.setTokenProvider(tokenManager::getAccessToken);
        CloudImageUploader.setHttpClient(okHttpClient);

        // 1. Tạo Notification Channel hệ thống và dọn dẹp channel/notification cũ nếu có
        SystemNotificationHelper.createNotificationChannel(this);
        android.app.NotificationManager notificationManager = (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (notificationManager != null) {
            notificationManager.cancel(9901);
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                try {
                    notificationManager.deleteNotificationChannel("attendance_bg_channel");
                } catch (Exception ignored) {}
            }
        }

        // 2. Buộc ứng dụng sử dụng cấu hình Dark Mode riêng từ bộ nhớ (is_dark_mode)
        SharedPreferences pref = getSharedPreferences("SHARE_PREFERENCES_APP", MODE_PRIVATE);
        boolean isDarkMode = pref.getBoolean("is_dark_mode", false);
        androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(
                isDarkMode ? androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES
                           : androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO
        );

        // 3. Khởi động chu kỳ đồng bộ thông báo nền định kỳ (AlarmManager, chạy âm thầm)
        if (tokenManager.hasToken()) {
            NotificationSyncReceiver.schedulePeriodicSync(this);
        }
    }
}