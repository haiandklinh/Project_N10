package com.example.attendanceapp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.example.attendanceapp.core.utils.CloudImageUploader;
import com.example.attendanceapp.data.dto.request.auth.ChangePasswordRequest;
import com.example.attendanceapp.data.dto.request.auth.LoginRequest;
import com.example.attendanceapp.data.dto.request.auth.RegisterRequest;
import com.example.attendanceapp.data.dto.request.auth.ResetPasswordRequest;
import com.example.attendanceapp.data.dto.response.auth.AuthResponse;
import com.example.attendanceapp.data.dto.response.auth.MessageResponse;
import com.example.attendanceapp.data.dto.response.auth.SendOtpResponse;
import com.example.attendanceapp.data.dto.response.auth.VerifyOtpResponse;
import com.example.attendanceapp.data.remote.AuthApi;
import com.example.attendanceapp.data.repository.AuthRepositoryImpl;
import com.example.attendanceapp.domain.exception.AppException;
import com.example.attendanceapp.domain.model.OtpPurpose;
import com.example.attendanceapp.domain.model.SavedAccountData;
import com.example.attendanceapp.domain.repository.AuthRepository;
import com.example.attendanceapp.domain.repository.SessionRepository;
import com.example.attendanceapp.domain.usecase.auth.ChangePasswordUseCase;
import com.example.attendanceapp.domain.usecase.auth.ForgotPasswordUseCase;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.After;
import org.junit.Test;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.lang.reflect.Proxy;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.Maybe;
import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.observers.TestObserver;
import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.ResponseBody;
import retrofit2.HttpException;
import retrofit2.Response;

/**
 * Unit tests for Cluster C (Auth OTP reset_token, PATCH /auth/change-password, and F6 JWT upload).
 */
public class ClusterCAuthAndUploadTest {

    private final Gson gson = new Gson();

    @After
    public void tearDown() {
        CloudImageUploader.resetForTesting();
    }

    // =========================================================================
    // 1. DTO Serialization / Deserialization (reset_token, OTP, change-password)
    // =========================================================================

    @Test
    public void testSendOtpResponse_handlesNullAndPresentOtp() {
        SendOtpResponse nonDebug = gson.fromJson("{\"OTP\":null,\"message\":\"OTP sent\"}", SendOtpResponse.class);
        assertNotNull(nonDebug);
        assertNull(nonDebug.getOtp());
        assertEquals("OTP sent", nonDebug.getMessage());

        SendOtpResponse debugPhone = gson.fromJson("{\"OTP\":\"482910\",\"message\":\"OTP sent\"}", SendOtpResponse.class);
        assertNotNull(debugPhone);
        assertEquals("482910", debugPhone.getOtp());
    }

    @Test
    public void testVerifyOtpResponse_parsesResetTokenAndVerifiedFlag() {
        VerifyOtpResponse verified = gson.fromJson(
                "{\"is_verified\":true,\"reset_token\":\"tok_abc123_xyz\"}",
                VerifyOtpResponse.class
        );
        assertTrue(verified.isVerified());
        assertEquals("tok_abc123_xyz", verified.getResetToken());

        VerifyOtpResponse failed = gson.fromJson(
                "{\"is_verified\":false,\"reset_token\":null}",
                VerifyOtpResponse.class
        );
        assertFalse(failed.isVerified());
        assertNull(failed.getResetToken());
    }

    @Test
    public void testRegisterAndResetPasswordRequest_serializeResetTokenField() {
        RegisterRequest reg = new RegisterRequest("0901234567", "secret123", "reg_tok_999");
        JsonObject regJson = JsonParser.parseString(gson.toJson(reg)).getAsJsonObject();
        assertEquals("0901234567", regJson.get("phone_number").getAsString());
        assertEquals("secret123", regJson.get("password").getAsString());
        assertEquals("reg_tok_999", regJson.get("reset_token").getAsString());
        assertEquals(3, regJson.size());

        ResetPasswordRequest reset = new ResetPasswordRequest("0901234567", "newPass123", "fp_tok_888");
        JsonObject resetJson = JsonParser.parseString(gson.toJson(reset)).getAsJsonObject();
        assertEquals("0901234567", resetJson.get("phone_number").getAsString());
        assertEquals("newPass123", resetJson.get("password").getAsString());
        assertEquals("fp_tok_888", resetJson.get("reset_token").getAsString());
        assertEquals(3, resetJson.size());
    }

    @Test
    public void testChangePasswordRequest_serializesExactBackendFields() {
        ChangePasswordRequest req = new ChangePasswordRequest("oldPass123", "newPass456");
        JsonObject json = JsonParser.parseString(gson.toJson(req)).getAsJsonObject();
        assertEquals("oldPass123", json.get("current_password").getAsString());
        assertEquals("newPass456", json.get("new_password").getAsString());
        assertEquals(2, json.size());
    }

    // =========================================================================
    // 2. AuthRepositoryImpl & ForgotPasswordUseCase reset_token enforcement
    // =========================================================================

    @Test
    public void testAuthRepository_verifyOtp_requiresNonEmptyResetToken() {
        AtomicReference<VerifyOtpResponse> nextVerifyResp = new AtomicReference<>();

        AuthApi fakeApi = (AuthApi) Proxy.newProxyInstance(
                AuthApi.class.getClassLoader(),
                new Class<?>[]{AuthApi.class},
                (proxy, method, args) -> {
                    if ("verifyRegisterOtp".equals(method.getName())
                            || "verifyForgotPasswordOtp".equals(method.getName())) {
                        return Single.just(nextVerifyResp.get());
                    }
                    throw new UnsupportedOperationException("Unexpected call: " + method.getName());
                }
        );

        AuthRepositoryImpl repo = new AuthRepositoryImpl(null, fakeApi, null, null, null, null);

        // Case A: Backend returns is_verified=true with valid reset_token -> returns trimmed token
        nextVerifyResp.set(new VerifyOtpResponse("  tok_single_use_123  ", true));
        TestObserver<String> okObs = repo.verifyOtp("0901234567", "123456", OtpPurpose.REGISTER).test();
        okObs.assertNoErrors();
        okObs.assertValue("tok_single_use_123");

        // Case B: Backend returns is_verified=true WITHOUT reset_token -> must FAIL (no fallback to phone!)
        nextVerifyResp.set(new VerifyOtpResponse(null, true));
        TestObserver<String> missingTokObs = repo.verifyOtp("0901234567", "123456", OtpPurpose.FORGOT_PASSWORD).test();
        missingTokObs.assertError(AppException.class);

        // Case C: Backend returns is_verified=false -> must FAIL
        nextVerifyResp.set(new VerifyOtpResponse(null, false));
        TestObserver<String> falseObs = repo.verifyOtp("0901234567", "000000", OtpPurpose.REGISTER).test();
        falseObs.assertError(AppException.class);
    }

    @Test
    public void testAuthRepository_registerAndResetPassword_enforceAndForwardResetToken() {
        AtomicReference<RegisterRequest> capturedReg = new AtomicReference<>();
        AtomicReference<ResetPasswordRequest> capturedReset = new AtomicReference<>();

        AuthApi fakeApi = (AuthApi) Proxy.newProxyInstance(
                AuthApi.class.getClassLoader(),
                new Class<?>[]{AuthApi.class},
                (proxy, method, args) -> {
                    if ("register".equals(method.getName())) {
                        capturedReg.set((RegisterRequest) args[0]);
                        return Completable.complete();
                    }
                    if ("resetPassword".equals(method.getName())) {
                        capturedReset.set((ResetPasswordRequest) args[0]);
                        return Single.just(new MessageResponse("Reset Success"));
                    }
                    throw new UnsupportedOperationException("Unexpected call: " + method.getName());
                }
        );

        AuthRepositoryImpl repo = new AuthRepositoryImpl(null, fakeApi, null, null, null, null);

        // Blank reset_token must fail locally without hitting API
        repo.register("0901234567", "pass123", "   ").test().assertError(AppException.class);
        assertNull(capturedReg.get());

        repo.resetPassword("0901234567", "newPass123", "").test().assertError(AppException.class);
        assertNull(capturedReset.get());

        // Valid reset_token is trimmed and sent in body
        repo.register("0901234567", "pass123", " reg_tok_ok ").test().assertComplete();
        assertNotNull(capturedReg.get());
        assertEquals("reg_tok_ok", capturedReg.get().getResetToken());

        repo.resetPassword("0901234567", "newPass123", " fp_tok_ok ").test().assertComplete();
        assertNotNull(capturedReset.get());
        assertEquals("fp_tok_ok", capturedReset.get().getResetToken());
    }

    @Test
    public void testForgotPasswordUseCase_forwardsResetTokenAndRejectsBlank() {
        AtomicReference<String> forwardedToken = new AtomicReference<>();
        AuthRepository fakeRepo = (AuthRepository) Proxy.newProxyInstance(
                AuthRepository.class.getClassLoader(),
                new Class<?>[]{AuthRepository.class},
                (proxy, method, args) -> {
                    if ("resetPassword".equals(method.getName())) {
                        forwardedToken.set((String) args[2]);
                        return Completable.complete();
                    }
                    throw new UnsupportedOperationException("Unexpected call: " + method.getName());
                }
        );

        ForgotPasswordUseCase useCase = new ForgotPasswordUseCase(fakeRepo);
        useCase.resetPassword("0901234567", "newPass123", "").test().assertError(IllegalArgumentException.class);
        assertNull(forwardedToken.get());

        useCase.resetPassword("0901234567", "newPass123", "tok_fp_777").test().assertComplete();
        assertEquals("tok_fp_777", forwardedToken.get());
    }

    // =========================================================================
    // 3. ChangePasswordUseCase (PATCH /auth/change-password, NEVER resetPassword)
    // =========================================================================

    @Test
    public void testChangePasswordUseCase_validatesInputsAndCallsChangePasswordDirectly() {
        List<String> calledEndpoints = new ArrayList<>();
        AtomicReference<ChangePasswordRequest> capturedChangeReq = new AtomicReference<>();
        AtomicReference<LoginRequest> capturedLoginReq = new AtomicReference<>();

        AuthApi fakeApi = (AuthApi) Proxy.newProxyInstance(
                AuthApi.class.getClassLoader(),
                new Class<?>[]{AuthApi.class},
                (proxy, method, args) -> {
                    calledEndpoints.add(method.getName());
                    if ("changePassword".equals(method.getName())) {
                        capturedChangeReq.set((ChangePasswordRequest) args[0]);
                        return Single.just(new MessageResponse("Password changed successfully"));
                    }
                    if ("login".equals(method.getName())) {
                        capturedLoginReq.set((LoginRequest) args[0]);
                        return Single.just(new AuthResponse("new_access_jwt", "new_refresh_jwt"));
                    }
                    throw new AssertionError("Should NOT call endpoint: " + method.getName());
                }
        );

        SessionRepository fakeSession = (SessionRepository) Proxy.newProxyInstance(
                SessionRepository.class.getClassLoader(),
                new Class<?>[]{SessionRepository.class},
                (proxy, method, args) -> {
                    if ("getCurrentUser".equals(method.getName())) {
                        return Maybe.empty();
                    }
                    if ("getSavedAccountData".equals(method.getName())) {
                        return Maybe.just(new SavedAccountData("Nguyen Van A", "Cong Ty Demo", "123456", "0901234567"));
                    }
                    throw new UnsupportedOperationException("Unexpected session call: " + method.getName());
                }
        );

        ChangePasswordUseCase useCase = new ChangePasswordUseCase(fakeApi, fakeSession, null);

        // Local validation checks
        useCase.execute("", "newPass123").test().assertError(IllegalArgumentException.class);
        useCase.execute("oldPass123", "123").test().assertError(IllegalArgumentException.class);
        useCase.execute("samePass123", "samePass123").test().assertError(IllegalArgumentException.class);
        assertTrue(calledEndpoints.isEmpty());

        // Valid change password: calls changePassword -> then login to refresh revoked session tokens
        useCase.execute("oldPass123", "newPass456").test().assertComplete();
        assertEquals(2, calledEndpoints.size());
        assertEquals("changePassword", calledEndpoints.get(0));
        assertEquals("login", calledEndpoints.get(1));
        assertFalse(calledEndpoints.contains("resetPassword"));
        assertEquals("oldPass123", capturedChangeReq.get().getCurrentPassword());
        assertEquals("newPass456", capturedChangeReq.get().getNewPassword());
        assertNotNull(capturedLoginReq.get());
    }

    @Test
    public void testChangePasswordUseCase_mapsHttp400WrongCurrentPassword() {
        AuthApi fakeApi = (AuthApi) Proxy.newProxyInstance(
                AuthApi.class.getClassLoader(),
                new Class<?>[]{AuthApi.class},
                (proxy, method, args) -> {
                    if ("changePassword".equals(method.getName())) {
                        ResponseBody errBody = ResponseBody.create(
                                "{\"detail\":\"Current password is incorrect\"}",
                                MediaType.parse("application/json")
                        );
                        HttpException http400 = new HttpException(Response.error(400, errBody));
                        return Single.error(http400);
                    }
                    throw new AssertionError("Must not call login or resetPassword on 400 error");
                }
        );

        ChangePasswordUseCase useCase = new ChangePasswordUseCase(fakeApi, null, null);
        TestObserver<Void> obs = useCase.execute("wrongOldPass", "newPass456").test();
        obs.assertError(err -> {
            assertTrue(err instanceof AppException);
            AppException appEx = (AppException) err;
            assertEquals(400, appEx.getHttpCode());
            assertEquals("INVALID_CURRENT_PASSWORD", appEx.getErrorCode());
            assertEquals("Mật khẩu hiện tại không chính xác", appEx.getMessage());
            return true;
        });
    }

    // =========================================================================
    // 4. F6: CloudImageUploader JWT Header Attachment + Local HTTP Wire Verification
    // =========================================================================

    @Test
    public void testCloudImageUploader_buildUploadRequest_attachesJwtHeaderAndMultipartFile() throws IOException {
        File tempFile = File.createTempFile("test_avatar_", ".jpg");
        tempFile.deleteOnExit();
        try (FileOutputStream fos = new FileOutputStream(tempFile)) {
            fos.write(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0x00, 0x10});
        }

        // With JWT token -> must attach Authorization: Bearer <token>
        Request authReq = CloudImageUploader.buildUploadRequest("http://10.0.2.2:8000/", tempFile, "  jwt.token.abc  ");
        assertEquals("POST", authReq.method());
        assertEquals("http://10.0.2.2:8000/upload", authReq.url().toString());
        assertEquals("Bearer jwt.token.abc", authReq.header("Authorization"));
        assertTrue(authReq.body() instanceof MultipartBody);
        MultipartBody multipart = (MultipartBody) authReq.body();
        assertEquals(1, multipart.size());
        assertTrue(multipart.part(0).headers().toString().contains("name=\"file\""));

        // Without JWT token -> no Authorization header
        Request noAuthReq = CloudImageUploader.buildUploadRequest("http://10.0.2.2:8000", tempFile, "   ");
        assertEquals("http://10.0.2.2:8000/upload", noAuthReq.url().toString());
        assertNull(noAuthReq.header("Authorization"));
    }

    @Test
    public void testCloudImageUploader_tokenProvider_resolvesTrimmedToken() {
        CloudImageUploader.setTokenProvider(() -> "  provider_jwt_123  ");
        assertEquals("provider_jwt_123", CloudImageUploader.resolveAccessToken(null));

        CloudImageUploader.setTokenProvider(() -> "   ");
        assertNull(CloudImageUploader.resolveAccessToken(null));
    }

    @Test
    public void testCloudImageUploader_realLocalHttpUpload_verifiesJwtOnWire() throws Exception {
        File tempFile = File.createTempFile("wire_avatar_", ".jpg");
        tempFile.deleteOnExit();
        try (FileOutputStream fos = new FileOutputStream(tempFile)) {
            fos.write(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0x00, 0x10, 0x4A, 0x46, 0x49, 0x46});
        }

        AtomicReference<String> receivedRequestLine = new AtomicReference<>();
        AtomicReference<String> receivedAuthHeader = new AtomicReference<>();
        AtomicReference<String> receivedContentType = new AtomicReference<>();
        AtomicBoolean running = new AtomicBoolean(true);

        ServerSocket serverSocket = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"));
        Thread serverThread = new Thread(() -> {
            while (running.get()) {
                try (Socket client = serverSocket.accept()) {
                    BufferedReader reader = new BufferedReader(
                            new InputStreamReader(client.getInputStream(), StandardCharsets.ISO_8859_1)
                    );
                    String requestLine = reader.readLine();
                    receivedRequestLine.set(requestLine);
                    String auth = null;
                    String contentType = null;
                    int contentLength = 0;
                    String line;
                    while ((line = reader.readLine()) != null && !line.isEmpty()) {
                        int sep = line.indexOf(':');
                        if (sep > 0) {
                            String name = line.substring(0, sep).trim().toLowerCase(Locale.ROOT);
                            String val = line.substring(sep + 1).trim();
                            if ("authorization".equals(name)) {
                                auth = val;
                            } else if ("content-type".equals(name)) {
                                contentType = val;
                            } else if ("content-length".equals(name)) {
                                contentLength = Integer.parseInt(val);
                            }
                        }
                    }
                    receivedAuthHeader.set(auth);
                    receivedContentType.set(contentType);
                    if (contentLength > 0) {
                        char[] buf = new char[contentLength];
                        int read = 0;
                        while (read < contentLength) {
                            int n = reader.read(buf, read, contentLength - read);
                            if (n < 0) break;
                            read += n;
                        }
                    }

                    String statusLine;
                    String jsonBody;
                    if ("Bearer valid_wire_jwt".equals(auth)) {
                        statusLine = "HTTP/1.1 200 OK";
                        jsonBody = "{\"url\":\"https://res.cloudinary.com/demo/image/upload/v1/ok.jpg\"}";
                    } else {
                        statusLine = "HTTP/1.1 401 Unauthorized";
                        jsonBody = "{\"detail\":\"Not authenticated\"}";
                    }
                    byte[] bodyBytes = jsonBody.getBytes(StandardCharsets.UTF_8);
                    String headers = statusLine + "\r\n"
                            + "Content-Type: application/json\r\n"
                            + "Content-Length: " + bodyBytes.length + "\r\n"
                            + "Connection: close\r\n\r\n";
                    OutputStream os = client.getOutputStream();
                    os.write(headers.getBytes(StandardCharsets.ISO_8859_1));
                    os.write(bodyBytes);
                    os.flush();
                } catch (IOException ignored) {
                    if (!running.get()) break;
                }
            }
        });
        serverThread.setDaemon(true);
        serverThread.start();

        try {
            CloudImageUploader.setHttpClient(new OkHttpClient());
            String baseUrl = "http://127.0.0.1:" + serverSocket.getLocalPort() + "/";

            // 1. Upload WITH valid JWT succeeds and returns URL
            String url = CloudImageUploader.uploadFileSync(baseUrl, tempFile, "valid_wire_jwt");
            assertEquals("https://res.cloudinary.com/demo/image/upload/v1/ok.jpg", url);
            assertTrue(receivedRequestLine.get().startsWith("POST /upload "));
            assertEquals("Bearer valid_wire_jwt", receivedAuthHeader.get());
            assertNotNull(receivedContentType.get());
            assertTrue(receivedContentType.get().startsWith("multipart/form-data"));

            // 2. Upload WITHOUT JWT gets HTTP 401
            try {
                CloudImageUploader.uploadFileSync(baseUrl, tempFile, null);
                fail("Expected IOException for HTTP 401 without JWT");
            } catch (IOException expected) {
                assertTrue(expected.getMessage().contains("HTTP 401"));
                assertNull(receivedAuthHeader.get());
            }
        } finally {
            running.set(false);
            serverSocket.close();
            serverThread.join(1000);
        }
    }
}
