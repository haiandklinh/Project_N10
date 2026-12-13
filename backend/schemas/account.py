

from pydantic import Field

from schemas.base import BaseSchema


class CheckPhoneRequest(BaseSchema):
    phone_number: str


class CheckPhoneResponse(BaseSchema):
    exist: bool


class LoginResponse(BaseSchema):
    access_token: str
    refresh_token: str


class LoginRequest(BaseSchema):
    phone_number: str
    password: str


class SendOTPRequest(BaseSchema):
    phone_number: str


class SendOTPResponse(BaseSchema):
    OTP: str | None = None
    message: str = "OTP sent"


class VerifyOTPResponse(BaseSchema):
    is_verified: bool
    reset_token: str | None = None


class VerifyOTPRequest(BaseSchema):
    phone_number: str
    OTP: str


class MessageResponse(BaseSchema):
    message: str


class RegisterRequest(BaseSchema):
    phone_number: str
    password: str = Field(min_length=6)
    reset_token: str = Field(min_length=1)


class ResetPasswordRequest(BaseSchema):
    phone_number: str
    password: str = Field(min_length=6)
    reset_token: str = Field(min_length=1)


class ChangePasswordRequest(BaseSchema):
    current_password: str = Field(min_length=1)
    new_password: str = Field(min_length=6)


class RefreshResponse(BaseSchema):
    access_token: str


class RefreshRequest(BaseSchema):
    refresh_token: str