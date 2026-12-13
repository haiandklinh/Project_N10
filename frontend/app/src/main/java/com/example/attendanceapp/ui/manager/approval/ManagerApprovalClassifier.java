package com.example.attendanceapp.ui.manager.approval;

import androidx.annotation.Nullable;

import com.example.attendanceapp.domain.model.ApprovalRequestType;
import com.example.attendanceapp.domain.model.ApprovalStatus;

import java.util.Locale;
import java.util.Map;

/**
 * Pure-JVM helpers for classifying manager approval notifications and resolving their status/detail.
 */
public final class ManagerApprovalClassifier {

    private ManagerApprovalClassifier() {
    }

    @Nullable
    public static ApprovalRequestType classifyNotificationType(@Nullable String rawType) {
        if (rawType == null || rawType.trim().isEmpty()) {
            return null;
        }
        String normalized = rawType.trim().toUpperCase(Locale.US);
        if ("CHANGE_WORK_SHIFT".equals(normalized)
                || "SHIFT_CHANGE_REQUEST".equals(normalized)
                || "CHANGE_WORK_SHIFT_REQUEST".equals(normalized)) {
            return ApprovalRequestType.SWAP;
        }
        if ("CHANGE_LEAVE_REQUEST".equals(normalized)
                || "LEAVE_REQUEST".equals(normalized)
                || (!normalized.contains("RESPONSE") && (normalized.contains("LEAVE") || normalized.contains("OFF")))) {
            return ApprovalRequestType.LEAVE;
        }
        if ("ATTENDANCE_ADJUSTMENT_REQUEST".equals(normalized)) {
            return ApprovalRequestType.ADJUSTMENT;
        }
        return null;
    }

    public static ApprovalStatus resolveEffectiveStatus(
            ApprovalRequestType type,
            @Nullable ApprovalStatus serverStatus,
            @Nullable ApprovalStatus pairedStatus,
            @Nullable ApprovalStatus savedStatus,
            boolean scheduleIndicatesApproved,
            boolean isPastDate
    ) {
        if (serverStatus != null && serverStatus != ApprovalStatus.PENDING) {
            return serverStatus;
        }
        if (pairedStatus != null) {
            return pairedStatus;
        }
        if (savedStatus != null) {
            return savedStatus;
        }
        if (scheduleIndicatesApproved && type != ApprovalRequestType.ADJUSTMENT) {
            return ApprovalStatus.APPROVED;
        }
        // Đơn điều chỉnh chấm công hầu hết gửi cho ngày đã qua -> KHÔNG tự đánh dấu APPROVED khi server vẫn là active/pending
        if (isPastDate && type != ApprovalRequestType.ADJUSTMENT) {
            return ApprovalStatus.APPROVED;
        }
        return ApprovalStatus.PENDING;
    }

    public static String extractMessageFromContent(@Nullable Map<String, Object> content) {
        if (content == null) {
            return "";
        }
        Object val = content.get("message");
        if (val == null) val = content.get("Message");
        if (val == null) val = content.get("message ");
        return val != null ? val.toString().trim() : "";
    }

    public static String formatAdjustmentDetail(@Nullable String shiftName, @Nullable Map<String, Object> content) {
        String base = (shiftName != null && !shiftName.trim().isEmpty())
                ? "Điều chỉnh: " + shiftName.trim()
                : "Điều chỉnh chấm công";
        if (content == null) {
            return base;
        }
        String inHhMm = extractShortTime(content.get("check_in_time"));
        String outHhMm = extractShortTime(content.get("check_out_time"));
        if (!inHhMm.isEmpty() || !outHhMm.isEmpty()) {
            return base + " (" + (!inHhMm.isEmpty() ? inHhMm : "--:--")
                    + " - " + (!outHhMm.isEmpty() ? outHhMm : "--:--") + ")";
        }
        return base;
    }

    private static String extractShortTime(@Nullable Object raw) {
        if (raw == null) return "";
        String s = raw.toString().trim();
        if (s.isEmpty() || "null".equalsIgnoreCase(s)) return "";
        int tIdx = s.indexOf('T');
        if (tIdx >= 0 && s.length() >= tIdx + 6) {
            return s.substring(tIdx + 1, tIdx + 6);
        }
        if (s.length() >= 5) {
            return s.substring(0, 5);
        }
        return s;
    }
}

