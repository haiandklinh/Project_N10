package com.example.attendanceapp.data.dto.request.auth;

import com.google.gson.annotations.SerializedName;

public class ResetPasswordRequest {
    @SerializedName("phone_number")
    private String phoneNumber;

    @SerializedName("password")
    private String newPassword;

    @SerializedName("reset_token")
    private String resetToken;

    public ResetPasswordRequest() {
    }

    public ResetPasswordRequest(String phoneNumber, String newPassword, String resetToken) {
        this.phoneNumber = phoneNumber;
        this.newPassword = newPassword;
        this.resetToken = resetToken;
    }

    public String getPhoneNumber() {
        return phoneNumber;
    }

    public void setPhoneNumber(String phoneNumber) {
        this.phoneNumber = phoneNumber;
    }

    public String getNewPassword() {
        return newPassword;
    }

    public void setNewPassword(String newPassword) {
        this.newPassword = newPassword;
    }

    public String getResetToken() {
        return resetToken;
    }

    public void setResetToken(String resetToken) {
        this.resetToken = resetToken;
    }
}
