package com.example.attendanceapp.domain.usecase.auth;

import com.example.attendanceapp.domain.model.OtpPurpose;
import com.example.attendanceapp.domain.repository.AuthRepository;

import javax.inject.Inject;

import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.Single;

public class ForgotPasswordUseCase {

    private final AuthRepository authRepository;

    @Inject
    public ForgotPasswordUseCase(AuthRepository authRepository) {
        this.authRepository = authRepository;
    }

    /**
     * Kiểm tra số điện thoại có tồn tại trên hệ thống trước khi gửi OTP
     */
    public Single<Boolean> checkPhoneExists(String phoneNumber) {
        if (phoneNumber == null || !phoneNumber.matches("^0\\d{9}$")) {
            return Single.error(new IllegalArgumentException("Số điện thoại không hợp lệ"));
        }
        return authRepository.checkPhoneExists(phoneNumber);
    }

    /**
     * Gửi mã OTP cho luồng Quên mật khẩu (luôn dùng OtpPurpose.FORGOT_PASSWORD)
     */
    public Single<String> sendOtp(String phoneNumber) {
        if (phoneNumber == null || !phoneNumber.matches("^0\\d{9}$")) {
            return Single.error(new IllegalArgumentException("Số điện thoại không hợp lệ"));
        }
        return authRepository.sendOtp(phoneNumber, OtpPurpose.FORGOT_PASSWORD);
    }

    /**
     * Xác thực mã OTP cho luồng Quên mật khẩu (luôn dùng OtpPurpose.FORGOT_PASSWORD)
     */
    public Single<String> verifyOtp(String phoneNumber, String otp) {
        return authRepository.verifyOtp(phoneNumber, otp, OtpPurpose.FORGOT_PASSWORD);
    }

    /**
     * Đặt lại mật khẩu mới (kèm reset_token single-use từ verify-otp)
     */
    public Completable resetPassword(String phoneNumber, String newPassword, String resetToken) {
        if (phoneNumber == null || phoneNumber.isEmpty()) {
            return Completable.error(new IllegalArgumentException("Số điện thoại không hợp lệ"));
        }
        if (newPassword == null || newPassword.length() < 6) {
            return Completable.error(new IllegalArgumentException("Mật khẩu phải chứa ít nhất 6 ký tự"));
        }
        if (resetToken == null || resetToken.trim().isEmpty()) {
            return Completable.error(new IllegalArgumentException("Phiên xác thực OTP đã hết hạn"));
        }
        return authRepository.resetPassword(phoneNumber, newPassword, resetToken);
    }
}
