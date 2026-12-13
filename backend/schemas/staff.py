from datetime import date as Date, time, datetime
from uuid import UUID

from pydantic import field_validator, model_validator

from core.time_utils import to_naive_local
from schemas.base import BaseSchema


class CreateProfileRequest(BaseSchema):
    fullName :str
    date :Date
    gender : str
    avatar : str


class ProfileResponse(BaseSchema) :
    fullName :str
    status :str
    date :Date
    gender : str
    avatar : str

class UpdateProfileRequest(BaseSchema):
    full_name: str | None = None
    gender: str | None = None
    avatar: str | None = None
    date: Date | None = None
class  NotificationResponse(BaseSchema) :
    send_person :str
    company_name:str
    content : dict
    send_at: datetime
    notification_type :str

class ListNotificationResponse(BaseSchema) :
    notifications: list[NotificationResponse]

class StaffWorkShiftResponse(BaseSchema):
    id_work_schedule: UUID
    id_work_shift: UUID
    name_shift: str
    start_time: time
    end_time: time
    allowed_check_in_time: time
    check_in_radius: float
    latitude: float
    longitude: float
class StaffWorkScheduleResponse(BaseSchema) :
    workday : Date
    workshits : list[StaffWorkShiftResponse]

class ListStaffWorkScheduleResponse(BaseSchema) :
    data : list[StaffWorkScheduleResponse]

class StaffShiftChangeRequest(BaseSchema) :
    id_work_shift_current : UUID
    id_work_shift_change : UUID
    workday :Date
    reason : str

class StaffLeaveRequest(BaseSchema) :
    work_day_off :Date
    id_work_shift_off :UUID
    reason :str

class JoinRequest(BaseSchema) :
    OTP :str
    fullname : str
    avatar : str

class JoinResponse(BaseSchema) :
    company :str
    OTP :str

class CompanyResponse(BaseSchema) :
    name_company : str
    name_manager : str
    position_staff : str
    id_manager : UUID
class ListCompany(BaseSchema) :
    data : list[CompanyResponse]

class StaffAdjustmentAttendance(BaseSchema):
    id_work_shift: UUID
    work_day: Date
    reason: str
    check_in_time: datetime | time | None = None
    check_out_time: datetime | time | None = None

    @field_validator("check_in_time", "check_out_time", mode="before")
    @classmethod
    def _empty_str_to_none(cls, v):
        if isinstance(v, str) and not v.strip():
            return None
        return v

    @model_validator(mode="after")
    def _validate_and_normalize_times(self):
        if self.check_in_time is None and self.check_out_time is None:
            raise ValueError("Cần cung cấp ít nhất giờ check-in hoặc giờ check-out đề xuất.")

        if isinstance(self.check_in_time, time) and not isinstance(self.check_in_time, datetime):
            self.check_in_time = datetime.combine(self.work_day, self.check_in_time)
        elif isinstance(self.check_in_time, datetime):
            self.check_in_time = to_naive_local(self.check_in_time)

        if isinstance(self.check_out_time, time) and not isinstance(self.check_out_time, datetime):
            self.check_out_time = datetime.combine(self.work_day, self.check_out_time)
        elif isinstance(self.check_out_time, datetime):
            self.check_out_time = to_naive_local(self.check_out_time)

        if self.check_in_time is not None and self.check_out_time is not None:
            if self.check_out_time <= self.check_in_time:
                raise ValueError("Giờ check-out phải sau giờ check-in.")
        return self