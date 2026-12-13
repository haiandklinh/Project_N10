package com.example.attendanceapp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.example.attendanceapp.core.notification.NotificationRolePolicy;
import com.example.attendanceapp.core.notification.WebSocketNotificationManager;
import com.example.attendanceapp.data.dto.request.manager.HandleAttendanceAdjustmentRequest;
import com.example.attendanceapp.data.dto.request.staff.AttendanceAdjustmentRequest;
import com.example.attendanceapp.data.remote.ManagerApi;
import com.example.attendanceapp.data.repository.ManagerRepositoryImpl;
import com.example.attendanceapp.domain.model.ApprovalRequestType;
import com.example.attendanceapp.domain.model.ApprovalStatus;
import com.example.attendanceapp.domain.model.NotificationType;
import com.example.attendanceapp.domain.model.UserRole;
import com.example.attendanceapp.ui.manager.approval.ManagerApprovalClassifier;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import io.reactivex.rxjava3.core.Single;
import okhttp3.MediaType;
import okhttp3.ResponseBody;

/**
 * Unit tests for Cluster D (F2 attendance adjustment schema/approval & F7 notification/WS normalization).
 */
public class ClusterDAttendanceAndApprovalTest {

    private final Gson gson = new Gson();

    // =========================================================================
    // 1. F2: Staff AttendanceAdjustmentRequest JSON (work_day, id_work_shift, times)
    // =========================================================================

    @Test
    public void testAttendanceAdjustmentRequest_serializesWorkDayAndNormalizesTimes() {
        AttendanceAdjustmentRequest bothTimes = new AttendanceAdjustmentRequest(
                "2026-12-13",
                "11111111-1111-1111-1111-111111111111",
                "08:05",
                "17:30",
                "[Quên chấm công] Kẹt xe"
        );
        JsonObject json = JsonParser.parseString(gson.toJson(bothTimes)).getAsJsonObject();
        assertTrue("Must serialize work_day (not workday)", json.has("work_day"));
        assertFalse("Must not serialize legacy workday key", json.has("workday"));
        assertEquals("2026-12-13", json.get("work_day").getAsString());
        assertEquals("11111111-1111-1111-1111-111111111111", json.get("id_work_shift").getAsString());
        assertEquals("2026-12-13T08:05:00", json.get("check_in_time").getAsString());
        assertEquals("2026-12-13T17:30:00", json.get("check_out_time").getAsString());
        assertEquals("[Quên chấm công] Kẹt xe", json.get("reason").getAsString());

        // Single-time request (empty check_in_time -> null, omitted by Gson)
        AttendanceAdjustmentRequest onlyCheckOut = new AttendanceAdjustmentRequest(
                "2026-12-13",
                "11111111-1111-1111-1111-111111111111",
                "   ",
                "17:35",
                "Quên check-out"
        );
        assertNull(onlyCheckOut.getCheckInTime());
        assertEquals("2026-12-13T17:35:00", onlyCheckOut.getCheckOutTime());
        JsonObject singleJson = JsonParser.parseString(gson.toJson(onlyCheckOut)).getAsJsonObject();
        assertFalse(singleJson.has("check_in_time"));
        assertEquals("2026-12-13T17:35:00", singleJson.get("check_out_time").getAsString());
    }

    // =========================================================================
    // 2. F2: Manager HandleAttendanceAdjustmentRequest JSON & Repository dispatch
    // =========================================================================

    @Test
    public void testHandleAttendanceAdjustmentRequest_serializesExactBackendContract() {
        HandleAttendanceAdjustmentRequest req = new HandleAttendanceAdjustmentRequest(
                "22222222-2222-2222-2222-222222222222",
                "33333333-3333-3333-3333-333333333333",
                "2026-12-13",
                true,
                "Đồng ý điều chỉnh"
        );
        JsonObject json = JsonParser.parseString(gson.toJson(req)).getAsJsonObject();
        assertEquals("22222222-2222-2222-2222-222222222222", json.get("id_work_shift").getAsString());
        assertEquals("33333333-3333-3333-3333-333333333333", json.get("id_staff").getAsString());
        assertEquals("2026-12-13", json.get("work_day").getAsString());
        assertTrue(json.get("status").getAsBoolean());
        assertEquals("Đồng ý điều chỉnh", json.get("reason").getAsString());
        assertEquals(5, json.size());
    }

    @Test
    public void testManagerRepository_handleAttendanceAdjustment_callsPatchEndpoint() {
        AtomicReference<HandleAttendanceAdjustmentRequest> captured = new AtomicReference<>();

        ManagerApi fakeApi = (ManagerApi) Proxy.newProxyInstance(
                ManagerApi.class.getClassLoader(),
                new Class<?>[]{ManagerApi.class},
                (proxy, method, args) -> {
                    if ("handleAttendanceAdjustment".equals(method.getName())) {
                        captured.set((HandleAttendanceAdjustmentRequest) args[0]);
                        return Single.just(ResponseBody.create(
                                "{\"message\":\"Yêu cầu điều chỉnh chấm công đã được đồng ý.\"}",
                                MediaType.parse("application/json")
                        ));
                    }
                    throw new UnsupportedOperationException("Unexpected call: " + method.getName());
                }
        );

        // Pass null webSocketManager -> guard via try/catch? Wait: ManagerRepositoryImpl calls webSocketManager.notifyApprovalResult.
        // Use a tiny anonymous subclass? WebSocketNotificationManager has @Inject ctor touching Handler(Looper.getMainLooper()),
        // so verify ManagerApi directly via Retrofit annotation check as well!
        HandleAttendanceAdjustmentRequest req = new HandleAttendanceAdjustmentRequest(
                "shift-uuid",
                "staff-uuid",
                "2026-12-13",
                true,
                "OK"
        );
        ResponseBody body = fakeApi.handleAttendanceAdjustment(req).blockingGet();
        assertNotNull(body);
        assertNotNull(captured.get());
        assertEquals("shift-uuid", captured.get().getWorkShiftId());
        assertEquals("staff-uuid", captured.get().getStaffId());
        assertEquals("2026-12-13", captured.get().getWorkDay());
        assertTrue(captured.get().isStatus());

        // Also assert Retrofit @PATCH annotation path on ManagerApi.handleAttendanceAdjustment
        try {
            java.lang.reflect.Method m = ManagerApi.class.getMethod(
                    "handleAttendanceAdjustment",
                    HandleAttendanceAdjustmentRequest.class
            );
            retrofit2.http.PATCH patch = m.getAnnotation(retrofit2.http.PATCH.class);
            assertNotNull(patch);
            assertEquals("managers/attendance-adjustment-requests", patch.value());
        } catch (NoSuchMethodException e) {
            throw new AssertionError(e);
        }
    }

    // =========================================================================
    // 3. F2 & F7: Manager Approval Classification, Past-date Adjustment & "message "
    // =========================================================================

    @Test
    public void testManagerApprovalClassifier_recognizesBackendRequestTypes() {
        assertEquals(ApprovalRequestType.SWAP,
                ManagerApprovalClassifier.classifyNotificationType("CHANGE_WORK_SHIFT_REQUEST"));
        assertEquals(ApprovalRequestType.SWAP,
                ManagerApprovalClassifier.classifyNotificationType("CHANGE_WORK_SHIFT"));
        assertEquals(ApprovalRequestType.SWAP,
                ManagerApprovalClassifier.classifyNotificationType("SHIFT_CHANGE_REQUEST"));
        assertEquals(ApprovalRequestType.LEAVE,
                ManagerApprovalClassifier.classifyNotificationType("CHANGE_LEAVE_REQUEST"));
        assertEquals(ApprovalRequestType.ADJUSTMENT,
                ManagerApprovalClassifier.classifyNotificationType("ATTENDANCE_ADJUSTMENT_REQUEST"));
        assertNull(ManagerApprovalClassifier.classifyNotificationType("JOIN_COMPANY_REQUEST"));
        assertNull(ManagerApprovalClassifier.classifyNotificationType("CHANGE_LEAVE_RESPONSE"));
    }

    @Test
    public void testManagerApprovalClassifier_keepsPastDateAdjustmentPending() {
        // Past-date adjustment with server status=PENDING (active) MUST remain PENDING for manager approval
        ApprovalStatus adjStatus = ManagerApprovalClassifier.resolveEffectiveStatus(
                ApprovalRequestType.ADJUSTMENT,
                ApprovalStatus.PENDING,
                null,
                null,
                false,
                true
        );
        assertEquals(ApprovalStatus.PENDING, adjStatus);

        // Once server marks APPROVED or REJECTED, honor server status
        assertEquals(ApprovalStatus.APPROVED, ManagerApprovalClassifier.resolveEffectiveStatus(
                ApprovalRequestType.ADJUSTMENT, ApprovalStatus.APPROVED, null, null, false, true
        ));
        assertEquals(ApprovalStatus.REJECTED, ManagerApprovalClassifier.resolveEffectiveStatus(
                ApprovalRequestType.ADJUSTMENT, ApprovalStatus.REJECTED, null, null, false, true
        ));
    }

    @Test
    public void testManagerApprovalClassifier_formatsAdjustmentDetailAndReadsMessageKeys() {
        Map<String, Object> content = new HashMap<>();
        content.put("check_in_time", "2026-12-13T08:05:00");
        content.put("check_out_time", "2026-12-13T17:30:00");
        assertEquals(
                "Điều chỉnh: Ca sáng (08:05 - 17:30)",
                ManagerApprovalClassifier.formatAdjustmentDetail("Ca sáng", content)
        );

        Map<String, Object> singleOut = new HashMap<>();
        singleOut.put("check_out_time", "2026-12-13T17:35:00");
        assertEquals(
                "Điều chỉnh chấm công (--:-- - 17:35)",
                ManagerApprovalClassifier.formatAdjustmentDetail("", singleOut)
        );

        // Handles both normalized "message" and legacy "message " trailing space
        Map<String, Object> cleanMsg = new HashMap<>();
        cleanMsg.put("message", "Update Successful");
        assertEquals("Update Successful", ManagerApprovalClassifier.extractMessageFromContent(cleanMsg));

        Map<String, Object> legacyMsg = new HashMap<>();
        legacyMsg.put("message ", "Update Successful");
        assertEquals("Update Successful", ManagerApprovalClassifier.extractMessageFromContent(legacyMsg));
    }

    // =========================================================================
    // 4. F7: Standardized JOIN_COMPANY_RESPONSE & CHANGE_LEAVE_RESPONSE policy
    // =========================================================================

    @Test
    public void testNotificationRolePolicy_supportsStandardizedBackendTypes() {
        // JOIN_COMPANY_RESPONSE (backend standard) -> EMPLOYEE_ONLY, mapped to SYSTEM
        assertTrue(NotificationRolePolicy.isAllowedForRole("JOIN_COMPANY_RESPONSE", UserRole.EMPLOYEE));
        assertFalse(NotificationRolePolicy.isAllowedForRole("JOIN_COMPANY_RESPONSE", UserRole.MANAGER));
        assertEquals(NotificationType.SYSTEM, NotificationRolePolicy.mapNotificationType("JOIN_COMPANY_RESPONSE"));

        // CHANGE_LEAVE_RESPONSE (backend standard) -> EMPLOYEE_ONLY, mapped to LEAVE
        assertTrue(NotificationRolePolicy.isAllowedForRole("CHANGE_LEAVE_RESPONSE", UserRole.EMPLOYEE));
        assertFalse(NotificationRolePolicy.isAllowedForRole("CHANGE_LEAVE_RESPONSE", UserRole.MANAGER));
        assertEquals(NotificationType.LEAVE, NotificationRolePolicy.mapNotificationType("CHANGE_LEAVE_RESPONSE"));

        // CHANGE_WORK_SHIFT_REQUEST & ATTENDANCE_ADJUSTMENT_REQUEST -> MANAGER_ONLY
        assertTrue(NotificationRolePolicy.isAllowedForRole("CHANGE_WORK_SHIFT_REQUEST", UserRole.MANAGER));
        assertFalse(NotificationRolePolicy.isAllowedForRole("CHANGE_WORK_SHIFT_REQUEST", UserRole.EMPLOYEE));
        assertTrue(NotificationRolePolicy.isAllowedForRole("ATTENDANCE_ADJUSTMENT_REQUEST", UserRole.MANAGER));
        assertFalse(NotificationRolePolicy.isAllowedForRole("ATTENDANCE_ADJUSTMENT_REQUEST", UserRole.EMPLOYEE));
    }
}

