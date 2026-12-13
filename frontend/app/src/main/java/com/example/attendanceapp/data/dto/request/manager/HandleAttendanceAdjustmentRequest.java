package com.example.attendanceapp.data.dto.request.manager;

import androidx.annotation.Nullable;

import com.google.gson.annotations.SerializedName;

public class HandleAttendanceAdjustmentRequest {

    @SerializedName("id_work_shift")
    private String workShiftId;

    @SerializedName("id_staff")
    private String staffId;

    @SerializedName("work_day")
    private String workDay;

    @SerializedName("status")
    private boolean status;

    @SerializedName("reason")
    @Nullable
    private String reason;

    public HandleAttendanceAdjustmentRequest() {
    }

    public HandleAttendanceAdjustmentRequest(
            String workShiftId,
            String staffId,
            String workDay,
            boolean status,
            @Nullable String reason
    ) {
        this.workShiftId = workShiftId;
        this.staffId = staffId;
        this.workDay = workDay;
        this.status = status;
        this.reason = reason;
    }

    public String getWorkShiftId() {
        return workShiftId;
    }

    public void setWorkShiftId(String workShiftId) {
        this.workShiftId = workShiftId;
    }

    public String getStaffId() {
        return staffId;
    }

    public void setStaffId(String staffId) {
        this.staffId = staffId;
    }

    public String getWorkDay() {
        return workDay;
    }

    public void setWorkDay(String workDay) {
        this.workDay = workDay;
    }

    public boolean isStatus() {
        return status;
    }

    public void setStatus(boolean status) {
        this.status = status;
    }

    @Nullable
    public String getReason() {
        return reason;
    }

    public void setReason(@Nullable String reason) {
        this.reason = reason;
    }
}

