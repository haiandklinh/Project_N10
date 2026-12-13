package com.example.attendanceapp.core.notification;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.attendanceapp.BuildConfig;
import com.example.attendanceapp.data.local.TokenManager;
import com.example.attendanceapp.data.local.dao.NotificationDao;
import com.example.attendanceapp.data.local.entity.NotificationEntity;
import com.example.attendanceapp.domain.model.Notification;
import com.example.attendanceapp.domain.model.NotificationType;
import com.example.attendanceapp.domain.model.UserRole;
import com.example.attendanceapp.domain.repository.AppStateRepository;

import org.json.JSONObject;

import java.time.LocalDateTime;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import javax.inject.Inject;
import javax.inject.Singleton;

import dagger.hilt.android.qualifiers.ApplicationContext;
import io.reactivex.rxjava3.core.Observable;
import io.reactivex.rxjava3.schedulers.Schedulers;
import io.reactivex.rxjava3.subjects.PublishSubject;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

@Singleton
public class WebSocketNotificationManager {

    private static final String TAG = "WebSocketNotification";
    private static final long RECONNECT_DELAY_MS = 5000L;

    private final Context context;
    private final NotificationDao notificationDao;
    private final TokenManager tokenManager;
    private final AppStateRepository appStateRepository;
    private final OkHttpClient client;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final PublishSubject<Notification> notificationSubject = PublishSubject.create();
    private final PublishSubject<Boolean> joinApprovalSubject = PublishSubject.create();

    private WebSocket webSocket;
    private String connectedUrl;
    private boolean isManuallyClosed = false;

    @Inject
    public WebSocketNotificationManager(
            @ApplicationContext Context context,
            NotificationDao notificationDao,
            TokenManager tokenManager,
            AppStateRepository appStateRepository
    ) {
        this.context = context;
        this.notificationDao = notificationDao;
        this.tokenManager = tokenManager;
        this.appStateRepository = appStateRepository;
        this.client = new OkHttpClient.Builder()
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .pingInterval(30, TimeUnit.SECONDS)
                .build();
    }

    public Observable<Notification> observeIncomingNotifications() {
        return notificationSubject.hide();
    }

    public Observable<Boolean> observeJoinApprovalResult() {
        return joinApprovalSubject.hide();
    }

    public synchronized void connect() {
        String token = tokenManager.getAccessToken();
        if (token == null || token.isEmpty()) {
            Log.d(TAG, "Cannot connect WebSocket: No access token");
            return;
        }

        String wsUrl = buildWebSocketUrl();
        if (webSocket != null) {
            if (wsUrl.equals(connectedUrl)) {
                return;
            }
            // Vai trò đã thay đổi (Manager <-> Employee): đóng kết nối cũ để nối đúng endpoint
            webSocket.close(1000, "Role changed");
            webSocket = null;
            connectedUrl = null;
        }

        isManuallyClosed = false;
        connectedUrl = wsUrl;
        Log.d(TAG, "Connecting to WebSocket: " + wsUrl);

        Request request = new Request.Builder()
                .url(wsUrl)
                .header("Authorization", "Bearer " + token)
                .build();

        webSocket = client.newWebSocket(request, new WebSocketListener() {
            @Override
            public void onOpen(@NonNull WebSocket webSocket, @NonNull Response response) {
                Log.d(TAG, "WebSocket connected successfully to " + wsUrl);
            }

            @Override
            public void onMessage(@NonNull WebSocket webSocket, @NonNull String text) {
                Log.d(TAG, "WebSocket message received: " + text);
                handleMessage(text);
            }

            @Override
            public void onClosing(@NonNull WebSocket webSocket, int code, @NonNull String reason) {
                Log.d(TAG, "WebSocket closing: " + reason);
                webSocket.close(1000, null);
            }

            @Override
            public void onClosed(@NonNull WebSocket webSocket, int code, @NonNull String reason) {
                Log.d(TAG, "WebSocket closed: " + reason);
                if (WebSocketNotificationManager.this.webSocket == webSocket) {
                    WebSocketNotificationManager.this.webSocket = null;
                    WebSocketNotificationManager.this.connectedUrl = null;
                }
                scheduleReconnect();
            }

            @Override
            public void onFailure(@NonNull WebSocket webSocket, @NonNull Throwable t, @Nullable Response response) {
                Log.w(TAG, "WebSocket failure: " + t.getMessage());
                if (WebSocketNotificationManager.this.webSocket == webSocket) {
                    WebSocketNotificationManager.this.webSocket = null;
                    WebSocketNotificationManager.this.connectedUrl = null;
                }
                scheduleReconnect();
            }
        });
    }

    public synchronized void disconnect() {
        isManuallyClosed = true;
        connectedUrl = null;
        if (webSocket != null) {
            webSocket.close(1000, "App closed");
            webSocket = null;
        }
    }

    public synchronized void reconnect() {
        disconnect();
        isManuallyClosed = false;
        connect();
    }

    private void scheduleReconnect() {
        if (isManuallyClosed) return;
        mainHandler.postDelayed(() -> {
            if (!isManuallyClosed && webSocket == null) {
                connect();
            }
        }, RECONNECT_DELAY_MS);
    }

    private String buildWebSocketUrl() {
        String base = BuildConfig.BASE_URL;
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        if (base.startsWith("https://")) {
            base = "wss://" + base.substring(8);
        } else if (base.startsWith("http://")) {
            base = "ws://" + base.substring(7);
        } else {
            base = "ws://" + base;
        }

        // Backend FastAPI endpoint:
        // /ws/manager/notifications cho Quản lý
        // /ws/staff/notifications cho Nhân viên
        UserRole role = appStateRepository.getUserRole();
        if (role == UserRole.EMPLOYEE) {
            return base + "/ws/staff/notifications";
        } else {
            return base + "/ws/manager/notifications";
        }
    }

    /**
     * Xử lý gói tin JSON nhận từ WebSocket Backend FastAPI.
     */
    public void handleMessage(String jsonStr) {
        try {
            JSONObject obj = new JSONObject(jsonStr);

            // Kiểm tra trường hợp backend gửi kết quả duyệt gia nhập: {"status": "True"} hoặc {"status": "False"}
            if (obj.has("status") && !obj.has("type") && !obj.has("Type")) {
                boolean isApproved = "true".equalsIgnoreCase(obj.optString("status"));
                joinApprovalSubject.onNext(isApproved);
                String title = isApproved ? "Yêu cầu gia nhập đã được duyệt" : "Yêu cầu gia nhập bị từ chối";
                String message = isApproved
                        ? "Chúc mừng! Quản lý đã phê duyệt yêu cầu gia nhập công ty của bạn."
                        : "Rất tiếc! Yêu cầu gia nhập công ty của bạn đã bị từ chối.";
                dispatchNotificationForRole(title, message, NotificationType.SYSTEM, UserRole.EMPLOYEE);
                return;
            }

            String event = obj.optString("event", "");
            String typeStr = obj.optString("type", obj.optString("Type", event));
            UserRole currentRole = appStateRepository.getUserRole();

            JSONObject data = obj.optJSONObject("data");
            if (data == null) {
                data = obj;
            }

            boolean employeeApprovalResponse = currentRole == UserRole.EMPLOYEE
                    && isApprovalResponseType(typeStr, data);
            if (!NotificationRolePolicy.isAllowedForRole(typeStr, currentRole) && !employeeApprovalResponse) {
                Log.d(TAG, "Ignored WebSocket notification type " + typeStr + " for role " + currentRole);
                return;
            }

            String title;
            String message;
            NotificationType type;

            switch (typeStr.toUpperCase()) {
                case "JOIN_COMPANY_REQUEST":
                    String staffName = data.optString("name_staff", "Nhân sự mới");
                    title = "Yêu cầu tham gia công ty";
                    message = staffName + " đã gửi yêu cầu xin gia nhập doanh nghiệp của bạn.";
                    type = NotificationType.SYSTEM;
                    break;

                case "ASSIGN_WORK_SCHEDULE":
                case "SCHEDULE_ASSIGNED":
                case "WORK_SCHEDULE_ASSIGNED":
                    title = "Lịch làm việc mới";
                    message = data.optString("message", data.optString("Message", "Quản lý đã xếp lịch làm việc mới cho bạn."));
                    type = NotificationType.SCHEDULE;
                    break;

                case "JOIN_COMPANY_RESPONSE":
                case "JOIN_COMPANY_REQUEST_RESPONSE":
                    boolean isApprovedReq = !"false".equalsIgnoreCase(data.optString("status", "true"))
                            && !data.optString("message", data.optString("Message", "")).toLowerCase(Locale.US).contains("từ chối")
                            && !data.optString("message", data.optString("Message", "")).toLowerCase(Locale.US).contains("reject");
                    joinApprovalSubject.onNext(isApprovedReq);
                    title = isApprovedReq ? "Yêu cầu gia nhập đã được duyệt" : "Yêu cầu gia nhập bị từ chối";
                    message = data.optString("message", data.optString("Message",
                            isApprovedReq
                                    ? "Chúc mừng! Quản lý đã phê duyệt yêu cầu gia nhập công ty của bạn."
                                    : "Rất tiếc! Yêu cầu gia nhập công ty của bạn đã bị từ chối."));
                    type = NotificationType.SYSTEM;
                    break;

                case "CHANGE_WORK_SHIFT":
                case "SHIFT_CHANGE_REQUEST":
                case "CHANGE_WORK_SHIFT_REQUEST":
                case "NEW_CHANGE_REQUEST":
                case "WORK_SCHEDULE_REQUEST":
                    title = "Yêu cầu đổi ca làm việc";
                    message = data.optString("message", data.optString("Message", data.optString("reason", "Có yêu cầu đổi ca mới từ nhân viên")));
                    type = NotificationType.SCHEDULE;
                    break;

                case "CHANGE_WORK_SHIFT_RESPONSE":
                case "SHIFT_CHANGE_RESPONSE":
                case "SHIFT_CHANGE_APPROVED":
                case "CHANGE_WORK_SHIFT_REJECTED":
                case "SHIFT_CHANGE_REJECTED":
                    boolean shiftApproved = isApprovalAccepted(typeStr, data, true);
                    title = shiftApproved ? "Yêu cầu đổi ca đã duyệt" : "Yêu cầu đổi ca bị từ chối";
                    message = approvalMessage(data, shiftApproved,
                            "Yêu cầu đổi ca của bạn đã được phê duyệt.",
                            "Yêu cầu đổi ca của bạn đã bị từ chối.");
                    type = NotificationType.SCHEDULE;
                    break;

                case "CHANGE_LEAVE_REQUEST":
                case "LEAVE_REQUEST":
                    title = "Đơn xin nghỉ phép mới";
                    message = data.optString("message", data.optString("Message", data.optString("reason", "Có đơn xin nghỉ phép mới cần duyệt")));
                    type = NotificationType.LEAVE;
                    break;

                case "CHANGE_LEAVE_RESPONSE":
                case "CHANGE_LEAVE_REQUEST_RESPONSE":
                case "LEAVE_RESPONSE":
                case "LEAVE_APPROVED":
                case "LEAVE_REJECTED":
                    boolean leaveApproved = isApprovalAccepted(typeStr, data, true);
                    title = leaveApproved ? "Đơn xin nghỉ phép đã duyệt" : "Đơn xin nghỉ phép bị từ chối";
                    message = approvalMessage(data, leaveApproved,
                            "Đơn xin nghỉ phép của bạn đã được quản lý phê duyệt.",
                            "Đơn xin nghỉ phép của bạn đã bị từ chối.");
                    type = NotificationType.LEAVE;
                    break;

                case "ATTENDANCE_ADJUSTMENT_REQUEST":
                    title = "Yêu cầu điều chỉnh chấm công";
                    message = data.optString("message", data.optString("Message", data.optString("reason", "Nhân viên yêu cầu điều chỉnh thời gian chấm công")));
                    type = NotificationType.ATTENDANCE;
                    break;

                case "ATTENDANCE_ADJUSTMENT_RESPONSE":
                case "ATTENDANCE_ADJUSTMENT_APPROVED":
                case "ATTENDANCE_ADJUSTMENT_REJECTED":
                    boolean adjustmentApproved = isApprovalAccepted(typeStr, data, true);
                    title = adjustmentApproved ? "Điều chỉnh chấm công đã duyệt" : "Điều chỉnh chấm công bị từ chối";
                    message = approvalMessage(data, adjustmentApproved,
                            "Yêu cầu điều chỉnh chấm công của bạn đã được phê duyệt.",
                            "Yêu cầu điều chỉnh chấm công của bạn đã bị từ chối.");
                    type = NotificationType.ATTENDANCE;
                    break;

                default:
                    if (isApprovalResponseType(typeStr, data)) {
                        boolean approved = isApprovalAccepted(typeStr, data, true);
                        String upper = typeStr != null ? typeStr.toUpperCase(Locale.US) : "";
                        if (upper.contains("SHIFT") || upper.contains("WORK_SCHEDULE") || upper.contains("CHANGE_WORK")) {
                            title = approved ? "Yêu cầu đổi ca đã duyệt" : "Yêu cầu đổi ca bị từ chối";
                            type = NotificationType.SCHEDULE;
                        } else if (upper.contains("LEAVE") || upper.contains("OFF")) {
                            title = approved ? "Đơn xin nghỉ phép đã duyệt" : "Đơn xin nghỉ phép bị từ chối";
                            type = NotificationType.LEAVE;
                        } else if (upper.contains("ADJUSTMENT")) {
                            title = approved ? "Điều chỉnh chấm công đã duyệt" : "Điều chỉnh chấm công bị từ chối";
                            type = NotificationType.ATTENDANCE;
                        } else {
                            title = approved ? "Yêu cầu đã được duyệt" : "Yêu cầu bị từ chối";
                            type = NotificationType.SYSTEM;
                        }
                        message = approvalMessage(data, approved,
                                "Yêu cầu của bạn đã được phê duyệt.",
                                "Yêu cầu của bạn đã bị từ chối.");
                    } else {
                        title = data.optString("title", data.optString("Title", "Thông báo mới"));
                        message = data.optString("message", data.optString("Message", "Bạn có thông báo mới từ hệ thống"));
                        type = NotificationRolePolicy.mapNotificationType(typeStr);
                    }
                    break;
            }

            dispatchNotificationForRole(title, message, type, currentRole);

        } catch (Exception e) {
            Log.e(TAG, "Error parsing WebSocket message", e);
        }
    }

    private boolean isApprovalResponseType(String typeStr, JSONObject data) {
        if (typeStr != null) {
            String upper = typeStr.trim().toUpperCase(Locale.US);
            if (upper.contains("RESPONSE") || upper.contains("APPROVED") || upper.contains("REJECTED")) {
                return true;
            }
        }
        if (data == null) return false;
        return data.has("status") || data.has("Status");
    }

    private boolean isApprovalAccepted(String typeStr, JSONObject data, boolean defaultApproved) {
        String type = typeStr != null ? typeStr.toUpperCase(Locale.US) : "";
        if (type.contains("REJECT") || type.contains("REFUSE") || type.contains("DENY")) {
            return false;
        }
        if (type.contains("APPROV") || type.contains("ACCEPT")) {
            return true;
        }
        if (data != null) {
            String status = data.optString("status", data.optString("Status", "")).trim().toLowerCase(Locale.US);
            if (!status.isEmpty()) {
                if (status.equals("false") || status.contains("reject") || status.contains("refuse")
                        || status.contains("tu_choi") || status.contains("deny")) {
                    return false;
                }
                if (status.equals("true") || status.contains("approv") || status.contains("accept")
                        || status.contains("dong_y")) {
                    return true;
                }
            }
            String message = data.optString("message",
                    data.optString("Message", data.optString("message ", ""))).toLowerCase(Locale.US);
            if (message.contains("từ chối") || message.contains("không chấp thuận")
                    || message.contains("reject") || message.contains("refuse")) {
                return false;
            }
            if (message.contains("đã duyệt") || message.contains("phê duyệt")
                    || message.contains("approved") || message.contains("accept")) {
                return true;
            }
        }
        return defaultApproved;
    }

    private String approvalMessage(JSONObject data, boolean approved, String approvedMessage, String rejectedMessage) {
        String message = "";
        if (data != null) {
            message = data.optString("message", data.optString("Message",
                    data.optString("message ", data.optString("reason", data.optString("Reason", ""))))).trim();
        }
        if (message.isEmpty()) {
            return approved ? approvedMessage : rejectedMessage;
        }
        return message;
    }

    /**
     * Tạo thông báo cho vai trò hiện tại, lưu vào Room DB, đẩy System Notification và phát Event.
     */
    public void dispatchNotification(String title, String message, NotificationType type) {
        dispatchNotificationForRole(title, message, type, null);
    }

    /**
     * Tạo thông báo chỉ khi người dùng hiện tại thuộc {@code targetRole}
     * (hoặc {@code targetRole == null} cho thông báo hệ thống chung).
     */
    public void dispatchNotificationForRole(
            String title,
            String message,
            NotificationType type,
            @Nullable UserRole targetRole
    ) {
        UserRole currentRole = appStateRepository.getUserRole();
        if (!NotificationRolePolicy.isTargetRoleAllowed(targetRole, currentRole)) {
            Log.d(TAG, "Blocked notification '" + title + "' for currentRole=" + currentRole + ", targetRole=" + targetRole);
            return;
        }

        Notification notification = new Notification(
                UUID.randomUUID().toString(),
                title,
                message,
                LocalDateTime.now(),
                type,
                false
        );

        // 1. Lưu vào Room DB bất đồng bộ với đúng role hiện tại
        notificationDao.insert(NotificationEntity.fromDomain(notification, currentRole.name()))
                .subscribeOn(Schedulers.io())
                .subscribe(() -> {
                    Log.d(TAG, "Saved notification to Room: " + notification.getId());
                }, throwable -> {
                    Log.e(TAG, "Error saving notification to Room", throwable);
                });

        // 2. Hiển thị thông báo trên thanh trạng thái / notification tray của thiết bị
        mainHandler.post(() -> {
            SystemNotificationHelper.showNotification(context, notification);
        });

        // 3. Bắn event realtime cho UI đang mở lắng nghe
        notificationSubject.onNext(notification);
    }

    // =====================================================================
    //          CÁC HÀM PHÁT SỰ KIỆN REALTIME TIỆN ÍCH (CHO WORKFLOW APP)
    // =====================================================================

    public void notifyJoinCompanyRequest(String employeeName) {
        String msg = (employeeName != null ? employeeName : "Nhân viên mới") + " đã gửi yêu cầu gia nhập công ty.";
        dispatchNotificationForRole("Yêu cầu gia nhập mới", msg, NotificationType.SYSTEM, UserRole.MANAGER);
    }

    public void notifyShiftChangeRequest(String employeeName, String workDay, String reason) {
        String msg = (employeeName != null ? employeeName : "Nhân viên") + " gửi yêu cầu đổi ca ngày " + workDay;
        if (reason != null && !reason.trim().isEmpty()) {
            msg += ": " + reason;
        }
        dispatchNotificationForRole("Yêu cầu đổi ca mới", msg, NotificationType.SCHEDULE, UserRole.MANAGER);
    }

    public void notifyLeaveRequest(String employeeName, String workDay, String reason) {
        String msg = (employeeName != null ? employeeName : "Nhân viên") + " xin nghỉ phép ngày " + workDay;
        if (reason != null && !reason.trim().isEmpty()) {
            msg += ": " + reason;
        }
        dispatchNotificationForRole("Đơn xin nghỉ phép mới", msg, NotificationType.LEAVE, UserRole.MANAGER);
    }

    public void notifyAttendanceAdjustment(String employeeName, String workday, String reason) {
        String msg = (employeeName != null ? employeeName : "Nhân viên") + " yêu cầu điều chỉnh công ngày " + workday;
        if (reason != null && !reason.trim().isEmpty()) {
            msg += ": " + reason;
        }
        dispatchNotificationForRole("Yêu cầu điều chỉnh chấm công", msg, NotificationType.ATTENDANCE, UserRole.MANAGER);
    }

    public void notifyApprovalResult(String requestType, boolean approved, String reason) {
        String title = (approved ? "Đã duyệt: " : "Từ chối: ") + requestType;
        String msg = reason != null && !reason.trim().isEmpty() ? reason : (approved ? "Yêu cầu của bạn đã được phê duyệt." : "Yêu cầu của bạn đã bị từ chối.");
        dispatchNotificationForRole(title, msg, NotificationType.SYSTEM, UserRole.EMPLOYEE);
    }

    public void notifyScheduleAssigned(String date) {
        String msg = "Quản lý đã xếp lịch làm việc mới cho ngày " + (date != null ? date : "sắp tới");
        dispatchNotificationForRole("Lịch làm việc mới", msg, NotificationType.SCHEDULE, UserRole.EMPLOYEE);
    }
}
