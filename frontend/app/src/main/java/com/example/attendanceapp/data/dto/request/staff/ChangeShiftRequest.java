package com.example.attendanceapp.data.dto.request.staff;

import com.google.gson.annotations.SerializedName;

public class ChangeShiftRequest {
    @SerializedName("id_work_shift_current")
    private String currentShiftId;

    @SerializedName("id_work_shift_change")
    private String targetShiftId;

    @SerializedName("workday")
    private String workDay;

    @SerializedName("reason")
    private String reason;

    public ChangeShiftRequest() {
    }

    public ChangeShiftRequest(String currentShiftId, String targetShiftId, String workDay, String reason) {
        this.currentShiftId = currentShiftId;
        this.targetShiftId = targetShiftId;
        this.workDay = workDay;
        this.reason = reason;
    }

    public String getCurrentShiftId() {
        return currentShiftId;
    }

    public void setCurrentShiftId(String currentShiftId) {
        this.currentShiftId = currentShiftId;
    }

    public String getTargetShiftId() {
        return targetShiftId;
    }

    public void setTargetShiftId(String targetShiftId) {
        this.targetShiftId = targetShiftId;
    }

    public String getWorkDay() {
        return workDay;
    }

    public void setWorkDay(String workDay) {
        this.workDay = workDay;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }
}
