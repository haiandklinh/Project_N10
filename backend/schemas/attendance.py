from datetime import time, date, datetime
from uuid import UUID

from schemas.base import BaseSchema


class CheckinRequest(BaseSchema):
    id_work_schedule: UUID
    check_in_time: datetime | None = None
    latitude_check_in: float
    longitude_check_in: float
    workday: date


class CheckoutRequest(BaseSchema):
    id_work_schedule: UUID
    check_out_time: datetime | None = None
    latitude_check_out: float
    longitude_check_out: float
    workday: date

class AttendanceRecordResponse(BaseSchema):
    id_work_schedule: UUID | None = None
    check_in_time: datetime | None = None
    check_out_time: datetime | None = None
    workday: date
    name_shift: str
    start_time: time
    end_time: time
    status: str | None = None


class ListAttendanceRecordResponse(BaseSchema):
    data: list[AttendanceRecordResponse]
    total_items: int
    total_pages: int
    current_page: int
    size: int


class ManagerAttendanceRecordResponse(AttendanceRecordResponse):
    id_staff: UUID
    name_staff: str
    avatar: str | None = None


class ListManagerAttendanceRecordResponse(BaseSchema):
    data: list[ManagerAttendanceRecordResponse]
    total_items: int
    total_pages: int
    current_page: int
    size: int
