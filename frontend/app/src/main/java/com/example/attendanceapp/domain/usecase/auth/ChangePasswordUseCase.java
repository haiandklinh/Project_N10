package com.example.attendanceapp.domain.usecase.auth;

import com.example.attendanceapp.data.dto.request.auth.ChangePasswordRequest;
import com.example.attendanceapp.data.dto.request.auth.LoginRequest;
import com.example.attendanceapp.data.local.TokenManager;
import com.example.attendanceapp.data.remote.ApiErrorMapper;
import com.example.attendanceapp.data.remote.AuthApi;
import com.example.attendanceapp.domain.exception.AppException;
import com.example.attendanceapp.domain.repository.SessionRepository;

import javax.inject.Inject;

import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.Single;

public class ChangePasswordUseCase {

    private final AuthApi authApi;
    private final SessionRepository sessionRepository;
    private final TokenManager tokenManager;

    @Inject
    public ChangePasswordUseCase(
            AuthApi authApi,
            SessionRepository sessionRepository,
            TokenManager tokenManager
    ) {
        this.authApi = authApi;
        this.sessionRepository = sessionRepository;
        this.tokenManager = tokenManager;
    }

    public Completable execute(String currentPassword, String newPassword) {
        if (currentPassword == null || currentPassword.isEmpty()) {
            return Completable.error(new IllegalArgumentException("Vui lòng nhập mật khẩu hiện tại"));
        }
        if (newPassword == null || newPassword.length() < 6) {
            return Completable.error(new IllegalArgumentException("Mật khẩu mới phải có ít nhất 6 ký tự"));
        }
        if (newPassword.equals(currentPassword)) {
            return Completable.error(new IllegalArgumentException("Mật khẩu mới không được trùng với mật khẩu hiện tại"));
        }

        // 1. Gọi thẳng endpoint PATCH /auth/change-password (JWT tự gắn bởi AuthInterceptor)
        return authApi.changePassword(new ChangePasswordRequest(currentPassword, newPassword))
                .onErrorResumeNext(throwable -> {
                    if (throwable instanceof retrofit2.HttpException) {
                        retrofit2.HttpException httpEx = (retrofit2.HttpException) throwable;
                        int code = httpEx.code();
                        String errBody = "";
                        try {
                            if (httpEx.response() != null && httpEx.response().errorBody() != null) {
                                errBody = httpEx.response().errorBody().string();
                            }
                        } catch (Exception ignored) { }
                        if (code == 400 && errBody.toLowerCase().contains("incorrect")) {
                            return Single.error(new AppException("Mật khẩu hiện tại không chính xác", 400, "INVALID_CURRENT_PASSWORD"));
                        }
                    }
                    return Single.error(throwable);
                })
                .flatMapCompletable(ignored ->
                        // 2. Lấy token mới cho phiên hiện tại vì backend đã thu hồi refresh token cũ sau khi đổi mật khẩu
                        getLoggedInPhoneNumber()
                                .flatMap(phoneNumber -> authApi.login(new LoginRequest(phoneNumber, newPassword)))
                                .doOnSuccess(newAuth -> {
                                    if (tokenManager != null && newAuth != null) {
                                        tokenManager.saveTokens(newAuth.getAccessToken(), newAuth.getRefreshToken());
                                    }
                                })
                                .ignoreElement()
                                .onErrorComplete()
                )
                .compose(ApiErrorMapper.forCompletable("Đổi mật khẩu thất bại"));
    }

    private Single<String> getLoggedInPhoneNumber() {
        if (sessionRepository == null) {
            return Single.error(new AppException("Không tìm thấy phiên người dùng", 404, "USER_NOT_FOUND"));
        }
        return sessionRepository.getCurrentUser()
                .map(user -> user.getPhoneNumber() != null ? user.getPhoneNumber().trim() : "")
                .filter(phone -> !phone.isEmpty())
                .switchIfEmpty(sessionRepository.getSavedAccountData()
                        .map(data -> data.phone != null ? data.phone.trim() : "")
                        .filter(phone -> !phone.isEmpty()))
                .switchIfEmpty(Single.error(new AppException("Không tìm thấy thông tin tài khoản đang đăng nhập", 404, "USER_NOT_FOUND")));
    }
}
