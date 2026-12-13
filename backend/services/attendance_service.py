from datetime import datetime, timedelta
import math
from uuid import UUID
from fastapi import HTTPException
from core.time_utils import now_local, to_naive_local
from repositories.attendance_repository import AttendanceRepository
from schemas.account import MessageResponse
from schemas.attendance import (
    AttendanceRecordResponse,
    CheckinRequest,
    CheckoutRequest,
    ListAttendanceRecordResponse,
    ListManagerAttendanceRecordResponse,
    ManagerAttendanceRecordResponse,
)

class AttendanceService:

    def __init__(self, repository: AttendanceRepository):
        self.repository = repository

    @staticmethod
    def _earliest_check_in_datetime(workday, workshift) -> datetime:
        """allowed_check_in_time là giờ SỚM NHẤT được check-in (hỗ trợ cả ca qua đêm)."""
        allowed_time = workshift.allowed_check_in_time
        start_time = getattr(workshift, "start_time", None)
        earliest_day = workday
        if start_time is not None and allowed_time > start_time:
            earliest_day = workday - timedelta(days=1)
        return datetime.combine(earliest_day, allowed_time)

    def check_valid_distance(self, latitude_check_out, longitude_check_out, latitude, longitude, check_in_radius):
        # Bán kính Trái Đất (tính bằng mét)
        R = 6371000

        # Chuyển đổi độ sang radian
        phi1 = math.radians(latitude_check_out)
        phi2 = math.radians(latitude)
        delta_phi = math.radians(latitude - latitude_check_out)
        delta_lambda = math.radians(longitude - longitude_check_out)

        # Công thức Haversine
        a = math.sin(delta_phi / 2.0) ** 2 + \
            math.cos(phi1) * math.cos(phi2) * \
            math.sin(delta_lambda / 2.0) ** 2

        c = 2 * math.atan2(math.sqrt(a), math.sqrt(1 - a))

        # Khoảng cách thực tế (mét)
        distance = R * c

        # Trả về True nếu khoảng cách thực tế <= bán kính cho phép
        return distance <= check_in_radius

    async def check_in(self, request: CheckinRequest, id_account) -> MessageResponse:
        staff = await self.repository.get_staff_by_id_account(id_account)
        if staff is None:
            raise HTTPException(404, "Not found user in the system")
        workshift = await self.repository.get_work_shift_by_staff(staff.id, request.id_work_schedule, request.workday)
        if workshift is None:
            raise HTTPException(404, "Work schedule not found")

        server_now = now_local()
        if getattr(workshift, "allowed_check_in_time", None) is not None:
            earliest_allowed = self._earliest_check_in_datetime(request.workday, workshift)
            if server_now < earliest_allowed:
                raise HTTPException(
                    422,
                    f"Chưa đến giờ cho phép check-in (từ {workshift.allowed_check_in_time.strftime('%H:%M')}).",
                )

        if self.check_valid_distance(request.latitude_check_in, request.longitude_check_in, workshift.latitude,
                                     workshift.longitude, workshift.check_in_radius) is False:
            raise HTTPException(422, "Distance is not valid")

        # Luôn ghi giờ server (Asia/Ho_Chi_Minh), bỏ qua check_in_time client gửi lên (#7)
        attendance_record = await self.repository.check_in(
            request.id_work_schedule,
            server_now,
            request.latitude_check_in,
            request.longitude_check_in,
        )
        if attendance_record is not None:
            return MessageResponse(
                message="Check in Successful"
            )
        return MessageResponse(
            message="Check in Failed"
        )

    async def check_out(self, request: CheckoutRequest, id_account) -> MessageResponse:
        staff = await self.repository.get_staff_by_id_account(id_account)
        if staff is None:
            raise HTTPException(404, "Not found user in the system")
        workshift = await self.repository.get_work_shift_by_staff(staff.id, request.id_work_schedule, request.workday)
        if workshift is None:
            raise HTTPException(404, "Work schedule not found")

        if self.check_valid_distance(request.latitude_check_out, request.longitude_check_out, workshift.latitude,
                                     workshift.longitude, workshift.check_in_radius) is False:
            raise HTTPException(422, "Distance is not valid")

        # Luôn ghi giờ server (Asia/Ho_Chi_Minh), bỏ qua check_out_time client gửi lên (#7)
        server_now = now_local()
        attendance_record = await self.repository.check_out(
            request.id_work_schedule,
            server_now,
            request.latitude_check_out,
            request.longitude_check_out,
        )
        if attendance_record is not None:
            return MessageResponse(
                message="Check out Successful"
            )
        return MessageResponse(
            message="Check out Failed"
        )

    async def get_attendance_record(self, id_manager, id_account, start_date, end_date, page, size) -> ListAttendanceRecordResponse:
        if not isinstance(id_manager, UUID):
            try:
                id_manager = UUID(str(id_manager))
            except ValueError as exc:
                raise HTTPException(422, "Invalid manager ID") from exc

        if start_date is not None and end_date is not None and start_date > end_date:
            raise HTTPException(422, "start_date must be less than or equal to end_date")

        staff = await self.repository.get_staff_by_id_account(id_account)
        if staff is None:
            raise HTTPException(404, "Not found user in the system")

        manager_staff = await self.repository.get_manager_staff(staff.id, id_manager)
        if manager_staff is None:
            raise HTTPException(403, "Staff does not belong to this company")

        offset = (page - 1) * size
        records, total_items = await self.repository.get_attendance_record(
            id_manager=id_manager,
            id_staff=staff.id,
            start_date=start_date,
            end_date=end_date,
            offset=offset,
            size=size
        )

        total_pages = math.ceil(total_items / size) if size > 0 else 0
        data = [
            AttendanceRecordResponse(
                id_work_schedule=work_schedule.id,
                check_in_time=to_naive_local(record.check_in_time),
                check_out_time=to_naive_local(record.check_out_time),
                workday=work_schedule.work_day,
                name_shift=workshift.name,
                start_time=workshift.start_time,
                end_time=workshift.end_time,
                status=record.status
            )
            for record, workshift, work_schedule in records
        ]

        return ListAttendanceRecordResponse(
            data=data,
            total_items=total_items,
            total_pages=total_pages,
            current_page=page,
            size=size
        )

    async def get_manager_attendance_records(
        self, id_account, id_staff, start_date, end_date, status, page, size
    ) -> ListManagerAttendanceRecordResponse:
        if start_date is not None and end_date is not None and start_date > end_date:
            raise HTTPException(422, "start_date must be less than or equal to end_date")

        manager = await self.repository.get_manager_by_id_account(id_account)
        if manager is None:
            raise HTTPException(404, "Not found Manager in the system")

        offset = (page - 1) * size
        records, total_items = await self.repository.get_manager_attendance_records(
            id_manager=manager.id,
            id_staff=id_staff,
            start_date=start_date,
            end_date=end_date,
            status=status,
            offset=offset,
            size=size,
        )

        total_pages = math.ceil(total_items / size) if size > 0 else 0
        data = [
            ManagerAttendanceRecordResponse(
                id_work_schedule=work_schedule.id,
                id_staff=staff.id,
                name_staff=staff.full_name,
                avatar=staff.avatar,
                check_in_time=to_naive_local(record.check_in_time),
                check_out_time=to_naive_local(record.check_out_time),
                workday=work_schedule.work_day,
                name_shift=workshift.name,
                start_time=workshift.start_time,
                end_time=workshift.end_time,
                status=record.status,
            )
            for record, workshift, work_schedule, staff in records
        ]

        return ListManagerAttendanceRecordResponse(
            data=data,
            total_items=total_items,
            total_pages=total_pages,
            current_page=page,
            size=size,
        )


