package com.example.attendanceapp.data.dto.request.staff;

import androidx.annotation.Nullable;

import com.google.gson.annotations.SerializedName;

public class AttendanceAdjustmentRequest {
    @SerializedName("work_day")
    private String workday;

    @SerializedName("id_work_shift")
    private String workShiftId;

    @SerializedName("check_in_time")
    @Nullable
    private String checkInTime;

    @SerializedName("check_out_time")
    @Nullable
    private String checkOutTime;

    @SerializedName("reason")
    private String reason;

    public AttendanceAdjustmentRequest() {
    }

    public AttendanceAdjustmentRequest(
            String workday,
            String workShiftId,
            @Nullable String checkInTime,
            @Nullable String checkOutTime,
            String reason
    ) {
        this.workday = workday;
        this.workShiftId = workShiftId;
        this.checkInTime = normalizeTimeField(workday, checkInTime);
        this.checkOutTime = normalizeTimeField(workday, checkOutTime);
        this.reason = reason;
    }

    @Nullable
    public static String normalizeTimeField(@Nullable String workDay, @Nullable String rawTime) {
        if (rawTime == null) {
            return null;
        }
        String trimmed = rawTime.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.contains("T")) {
            return trimmed;
        }
        String cleanDay = workDay != null ? workDay.trim() : "";
        if (!cleanDay.isEmpty()) {
            if (trimmed.matches("^\\d{2}:\\d{2}$")) {
                return cleanDay + "T" + trimmed + ":00";
            }
            if (trimmed.matches("^\\d{2}:\\d{2}:\\d{2}$")) {
                return cleanDay + "T" + trimmed;
            }
        }
        return trimmed;
    }

    public String getWorkday() {
        return workday;
    }

    public void setWorkday(String workday) {
        this.workday = workday;
    }

    public String getWorkShiftId() {
        return workShiftId;
    }

    public void setWorkShiftId(String workShiftId) {
        this.workShiftId = workShiftId;
    }

    @Nullable
    public String getCheckInTime() {
        return checkInTime;
    }

    public void setCheckInTime(@Nullable String checkInTime) {
        this.checkInTime = normalizeTimeField(this.workday, checkInTime);
    }

    @Nullable
    public String getCheckOutTime() {
        return checkOutTime;
    }

    public void setCheckOutTime(@Nullable String checkOutTime) {
        this.checkOutTime = normalizeTimeField(this.workday, checkOutTime);
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }
}