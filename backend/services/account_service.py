import json
import secrets
from uuid import UUID

from fastapi import HTTPException
from jwt import ExpiredSignatureError, InvalidTokenError

from core.config import settings
from core.redis_custom import redis_client
from core.security import verify_password, create_token, decode_token
from repositories.account_repository import AccountRepository
from schemas.account import (
    ChangePasswordRequest,
    CheckPhoneRequest,
    CheckPhoneResponse,
    LoginRequest,
    LoginResponse,
    MessageResponse,
    RefreshRequest,
    RefreshResponse,
    RegisterRequest,
    ResetPasswordRequest,
    SendOTPRequest,
    SendOTPResponse,
    VerifyOTPRequest,
    VerifyOTPResponse,
)

OTP_TTL_SECONDS = 180
RESET_TOKEN_TTL_SECONDS = 600
OTP_MAX_SEND_PER_WINDOW = 5
OTP_SEND_WINDOW_SECONDS = 300
OTP_MAX_VERIFY_ATTEMPTS = 5
LOGIN_MAX_FAILS_PER_WINDOW = 20
LOGIN_FAIL_WINDOW_SECONDS = 300
CHECK_PHONE_MAX_PER_WINDOW = 30
CHECK_PHONE_WINDOW_SECONDS = 60


class AccountService:

    def __init__(self, repository: AccountRepository):
        self.repository = repository

    @staticmethod
    async def _enforce_rate_limit(key: str, limit: int, window_seconds: int, detail: str) -> None:
        count = await redis_client.incr(key)
        if count == 1:
            await redis_client.expire(key, window_seconds)
        if count > limit:
            raise HTTPException(status_code=429, detail=detail)

    @staticmethod
    def _otp_key(purpose: str, phone: str) -> str:
        return f"otp:{purpose}:{phone}"

    @staticmethod
    def _otp_attempts_key(purpose: str, phone: str) -> str:
        return f"otp:attempts:{purpose}:{phone}"

    @staticmethod
    def _otp_send_limit_key(purpose: str, phone: str) -> str:
        return f"otp:send_limit:{purpose}:{phone}"

    @staticmethod
    def _reset_token_key(token: str) -> str:
        return f"otp:token:{token}"

    async def check_phone(self, request: CheckPhoneRequest) -> CheckPhoneResponse:
        phone = request.phone_number.strip()
        await self._enforce_rate_limit(
            f"ratelimit:check_phone:{phone}",
            CHECK_PHONE_MAX_PER_WINDOW,
            CHECK_PHONE_WINDOW_SECONDS,
            "Too many requests. Please try again later.",
        )
        account = await self.repository.get_account_by_phone(phone)

        return CheckPhoneResponse(
            exist=account is not None
        )

    async def login(self, request: LoginRequest) -> LoginResponse:
        phone = request.phone_number.strip()
        fail_key = f"ratelimit:login:{phone}"
        existing_fails = await redis_client.get(fail_key)
        if existing_fails is not None and int(existing_fails) >= LOGIN_MAX_FAILS_PER_WINDOW:
            raise HTTPException(
                status_code=429,
                detail="Too many failed login attempts. Please try again later.",
            )

        account = await self.repository.get_account_by_phone(phone)

        if account is None or not verify_password(request.password, account.password):
            count = await redis_client.incr(fail_key)
            if count == 1:
                await redis_client.expire(fail_key, LOGIN_FAIL_WINDOW_SECONDS)
            raise HTTPException(
                status_code=401,
                detail="Invalid phone number or password"
            )

        await redis_client.delete(fail_key)
        access_token = create_token(account.id, "access_token")
        refresh_token = await self.repository.create_refresh_token(account.id)
        return LoginResponse(
            access_token=access_token,
            refresh_token=refresh_token
        )

    async def send_otp(self, request: SendOTPRequest, purpose: str = "register") -> SendOTPResponse:
        if purpose not in ("register", "reset"):
            raise HTTPException(status_code=400, detail="Invalid OTP purpose")

        phone = request.phone_number.strip()
        if not phone:
            raise HTTPException(status_code=422, detail="Phone number is required")

        await self._enforce_rate_limit(
            self._otp_send_limit_key(purpose, phone),
            OTP_MAX_SEND_PER_WINDOW,
            OTP_SEND_WINDOW_SECONDS,
            "Too many OTP requests. Please wait before trying again.",
        )

        account = await self.repository.get_account_by_phone(phone)
        if purpose == "register" and account is not None:
            raise HTTPException(status_code=409, detail="Phone number already registered")
        if purpose == "reset" and account is None:
            raise HTTPException(status_code=404, detail="Account not found")

        otp = str(secrets.randbelow(1000000)).zfill(6)
        await redis_client.set(self._otp_key(purpose, phone), otp, ex=OTP_TTL_SECONDS)
        await redis_client.delete(self._otp_attempts_key(purpose, phone))

        # Chỉ trả OTP trong response cho các SĐT demo nằm trong env OTP_DEBUG_PHONES (mặc định rỗng)
        debug_otp = otp if phone in settings.otp_debug_phones_set else None
        return SendOTPResponse(
            OTP=debug_otp,
            message="OTP sent"
        )

    async def verify_otp(self, request: VerifyOTPRequest, purpose: str = "register") -> VerifyOTPResponse:
        if purpose not in ("register", "reset"):
            raise HTTPException(status_code=400, detail="Invalid OTP purpose")

        phone = request.phone_number.strip()
        otp_key = self._otp_key(purpose, phone)
        attempts_key = self._otp_attempts_key(purpose, phone)

        stored_otp = await redis_client.get(otp_key)
        if stored_otp is None or not secrets.compare_digest(request.OTP.strip(), stored_otp):
            attempts = await redis_client.incr(attempts_key)
            if attempts == 1:
                await redis_client.expire(attempts_key, OTP_TTL_SECONDS)
            if attempts >= OTP_MAX_VERIFY_ATTEMPTS:
                await redis_client.delete(otp_key)
                await redis_client.delete(attempts_key)
                raise HTTPException(
                    status_code=429,
                    detail="Too many invalid OTP attempts. Please request a new OTP.",
                )
            return VerifyOTPResponse(is_verified=False, reset_token=None)

        # OTP hợp lệ: xóa ngay OTP (dùng 1 lần) và cấp reset_token dùng 1 lần gắn đúng phone + purpose
        await redis_client.delete(otp_key)
        await redis_client.delete(attempts_key)

        reset_token = secrets.token_urlsafe(32)
        payload = json.dumps({"phone": phone, "purpose": purpose})
        await redis_client.set(self._reset_token_key(reset_token), payload, ex=RESET_TOKEN_TTL_SECONDS)

        return VerifyOTPResponse(
            is_verified=True,
            reset_token=reset_token
        )

    async def _consume_reset_token(self, token: str, expected_phone: str, expected_purpose: str) -> None:
        clean_token = token.strip()
        if not clean_token:
            raise HTTPException(status_code=400, detail="Invalid or expired verification token")

        raw = await redis_client.getdel(self._reset_token_key(clean_token))
        if raw is None:
            raise HTTPException(status_code=400, detail="Invalid or expired verification token")

        try:
            payload = json.loads(raw)
        except (ValueError, TypeError) as exc:
            raise HTTPException(status_code=400, detail="Invalid verification token") from exc

        if payload.get("phone") != expected_phone or payload.get("purpose") != expected_purpose:
            raise HTTPException(
                status_code=400,
                detail="Verification token does not match phone number or purpose",
            )

    async def register(self, request: RegisterRequest) -> MessageResponse:
        phone = request.phone_number.strip()
        await self._consume_reset_token(request.reset_token, expected_phone=phone, expected_purpose="register")

        new_account = await self.repository.create_account(phone, request.password)
        if new_account is None:
            raise HTTPException(status_code=409, detail="Phone number already registered")
        return MessageResponse(
            message="Register Success"
        )

    async def reset_password(self, request: ResetPasswordRequest) -> MessageResponse:
        phone = request.phone_number.strip()
        await self._consume_reset_token(request.reset_token, expected_phone=phone, expected_purpose="reset")

        account = await self.repository.update_account(phone, request.password)
        if account is None:
            raise HTTPException(status_code=404, detail="Account not found")
        await self.repository.revoke_all_refresh_tokens(account.id)
        return MessageResponse(
            message="Reset Success"
        )

    async def change_password(self, request: ChangePasswordRequest, id_account: UUID) -> MessageResponse:
        account = await self.repository.get_account_by_id(id_account)
        if account is None:
            raise HTTPException(status_code=404, detail="Account not found")

        if not verify_password(request.current_password, account.password):
            raise HTTPException(status_code=400, detail="Current password is incorrect")

        if request.new_password == request.current_password:
            raise HTTPException(status_code=400, detail="New password must be different from current password")

        await self.repository.update_password_by_id(account.id, request.new_password)
        await self.repository.revoke_all_refresh_tokens(account.id)
        return MessageResponse(
            message="Password changed successfully"
        )

    async def refresh_token(
            self,
            request: RefreshRequest
    ) -> RefreshResponse:

        try:
            # 1. Decode và kiểm tra JWT
            payload = decode_token(request.refresh_token)

            # 2. Đây phải là refresh token
            if payload.get("type") != "refresh_token":
                raise HTTPException(
                    status_code=401,
                    detail="Refresh token required"
                )

            # 3. Lấy account_id
            account_id = payload.get("sub")

            if account_id is None:
                raise HTTPException(
                    status_code=401,
                    detail="Invalid refresh token"
                )

            try:
                account_uuid = UUID(str(account_id))
            except ValueError:
                raise HTTPException(
                    status_code=401,
                    detail="Invalid refresh token"
                )

            # 4. Kiểm tra refresh token trong DB
            result = await self.repository.get_rf_token_by_token(
                request.refresh_token
            )

            if result is None or result.id_account != account_uuid:
                raise HTTPException(
                    status_code=401,
                    detail="Refresh token not found"
                )

            # 5. Kiểm tra token đã bị revoke chưa
            if result.is_revoked:
                raise HTTPException(
                    status_code=401,
                    detail="Refresh token has been revoked"
                )

            # 6. Tạo access token mới
            new_access_token = create_token(
                account_id,
                "access_token"
            )

            return RefreshResponse(
                access_token=new_access_token
            )

        except ExpiredSignatureError:
            raise HTTPException(
                status_code=401,
                detail="Refresh token expired"
            )

        except InvalidTokenError:
            raise HTTPException(
                status_code=401,
                detail="Invalid refresh token"
            )

    async def logout(self, request: RefreshRequest) -> MessageResponse:
        await self.repository.revoked_refresh_token(request.refresh_token)
        return MessageResponse(
            message="Logout Success"
        )

