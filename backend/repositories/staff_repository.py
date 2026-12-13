from uuid import UUID

from sqlalchemy import or_, select
from sqlalchemy.ext.asyncio import AsyncSession

from core.config import settings
from core.time_utils import now_local
from models.account import Account
from models.attendance_record import AttendanceRecord
from models.manager import Manager
from models.manager_staff import ManagerStaff
from models.notification import Notification
from models.staff import Staff
from models.work_schedule import WorkSchedule
from models.work_shift import WorkShift
from schemas.staff import StaffAdjustmentAttendance


class AttendanceAdjustmentScheduleConflictError(Exception):
    pass


class AttendanceAdjustmentValidationError(Exception):
    pass


class AttendanceAdjustmentDuplicatePendingError(Exception):
    pass


class StaffRepository:
    def __init__(self, db: AsyncSession):
        self.db = db

    async def get_profile_by_id_account(self, id_account):
        result = await self.db.execute(
            select(Staff)
            .where(Staff.id_account == id_account)
        )

        return result.scalar_one_or_none()

    async def get_companies(self, id_staff):
        result = await self.db.execute(
            select(Manager, ManagerStaff.position)
            .join(ManagerStaff, ManagerStaff.id_manager == Manager.id)
            .where(ManagerStaff.id_staff == id_staff)
        )

        return result.all()

    async def create_profile(self, fullName, gender, avatar, date, id_account):
        result = await self.get_profile_by_id_account(id_account)
        if result is not None:
            return None  # Kiểm tra xem profile đã từng được tạo hay chưa
        staff = Staff(
            full_name=fullName,
            date_of_birth=date,
            gender=gender,
            avatar=avatar,
            id_account=id_account
        )
        self.db.add(staff)

        await self.db.commit()
        await self.db.refresh(staff)

        return staff

    async def update_profile(self, full_name, gender, avatar, date, id_account):

        profile = await self.get_profile_by_id_account(id_account)

        if profile is None:
            return None

        if full_name is not None:
            profile.full_name = full_name

        if gender is not None:
            profile.gender = gender

        if avatar is not None:
            profile.avatar = avatar

        if date is not None:
            profile.date_of_birth = date

        await self.db.commit()
        await self.db.refresh(profile)

        return profile

    async def get_work_schedule_by_staff(
            self,
            id_staff,
            id_manager
    ):
        result = await self.db.execute(
            select(WorkSchedule.work_day,
                   WorkSchedule.id,
                   WorkShift.id.label("id_work_shift"),
                   WorkShift.start_time,
                   WorkShift.end_time,
                   WorkShift.name,
                   WorkShift.allowed_check_in_time,
                   WorkShift.check_in_radius,
                   WorkShift.latitude,
                   WorkShift.longitude)
            .join(
                WorkShift,
                WorkSchedule.id_work_shift == WorkShift.id
            )
            .where(
                WorkSchedule.id_staff == id_staff,
                WorkShift.id_manager == id_manager,
                WorkSchedule.status == True
            )
        )

        return result.all()

    async def get_work_shift_by_id(self, id_work_shift_current, id_manager):
        result = await self.db.execute(
            select(WorkShift)
            .where(WorkShift.id == id_work_shift_current,
                   WorkShift.id_manager == id_manager)
        )
        return result.scalar_one_or_none()

    async def create_notification_change_shift(self, workday, reason, id_staff, id_manager, staff_name, name_shift_cur,
                                               id_work_shift_current, name_shift_change,
                                               id_work_shift_change):
        content = {
            "name_shift_cur": name_shift_cur,
            "id_work_shift_cur": str(id_work_shift_current),
            "name_shift_change": name_shift_change,
            "id_work_shift_change": str(id_work_shift_change),
            "name_staff": staff_name,
            "workday": str(workday),
            "reason": reason
        }
        notification = Notification(
            id_staff=id_staff,
            id_manager=id_manager,
            title="Yêu cầu đổi ca",
            content=content,
            created_at=now_local(),
            notification_type=settings.CHANGE_WORK_SHIFT_REQUEST
        )
        self.db.add(notification)
        await self.db.commit()
        await self.db.refresh(notification)
        return notification

    async def create_notification_leave(self, id_staff, name_staff, id_manager, name_work_shift_off, id_work_shift_off,
                                        work_day_off, reason):
        content = {
            "name_staff": name_staff,
            "name_work_shift_off": name_work_shift_off,
            "id_work_shift_off": str(id_work_shift_off),
            "work_day_off": work_day_off.isoformat(),
            "reason": reason
        }
        notification = Notification(
            id_staff=id_staff,
            id_manager=id_manager,
            title="Yêu cầu xin nghỉ",
            content=content,
            created_at=now_local(),
            notification_type=settings.CHANGE_LEAVE_REQUEST
        )
        self.db.add(notification)
        await self.db.commit()
        await self.db.refresh(notification)
        return notification

    async def create_attendance_adjustment_request(
            self,
            staff: Staff,
            id_manager: UUID,
            request: StaffAdjustmentAttendance
    ) -> Notification | None:
        result = await self.db.execute(
            select(WorkSchedule.id, WorkShift.name)
            .join(WorkShift, WorkSchedule.id_work_shift == WorkShift.id)
            .where(
                WorkSchedule.id_work_shift == request.id_work_shift,
                WorkSchedule.id_staff == staff.id,
                WorkSchedule.work_day == request.work_day,
                WorkSchedule.status == True,
                WorkShift.id_manager == id_manager
            )
            .limit(2)
        )
        schedule_rows = result.all()
        if not schedule_rows:
            return None
        if len(schedule_rows) > 1:
            raise AttendanceAdjustmentScheduleConflictError

        schedule_id, shift_name = schedule_rows[0]

        # Kiểm tra bản ghi chấm công hiện tại của ca để áp dụng luật đủ giờ (#12):
        # - Chưa có bản ghi chấm công -> bắt buộc đủ cả check_in_time và check_out_time
        # - Đã có bản ghi -> cho phép gửi 1 giờ (check_in hoặc check_out), nhưng sau khi ghép phải đủ 2 giờ và out > in
        rec_res = await self.db.execute(
            select(AttendanceRecord)
            .where(AttendanceRecord.id_work_schedule == schedule_id)
            .order_by(AttendanceRecord.check_in_time.desc())
            .limit(1)
        )
        existing_record = rec_res.scalar_one_or_none()
        if existing_record is None:
            if request.check_in_time is None or request.check_out_time is None:
                raise AttendanceAdjustmentValidationError(
                    "Chưa có bản ghi chấm công cho ca này, cần cung cấp đủ cả giờ check-in và giờ check-out."
                )
        else:
            effective_in = request.check_in_time or existing_record.check_in_time
            effective_out = request.check_out_time or existing_record.check_out_time
            if effective_in is None or effective_out is None:
                raise AttendanceAdjustmentValidationError(
                    "Bản ghi chấm công hiện tại đang thiếu giờ còn lại, vui lòng nhập đủ giờ check-in và check-out."
                )
            if effective_out <= effective_in:
                raise AttendanceAdjustmentValidationError(
                    "Giờ check-out phải sau giờ check-in."
                )

        # Chặn tạo trùng yêu cầu điều chỉnh đang chờ duyệt cho cùng ca
        pending_res = await self.db.execute(
            select(Notification.id)
            .where(
                Notification.id_manager == id_manager,
                Notification.id_staff == staff.id,
                Notification.notification_type == settings.ATTENDANCE_ADJUSTMENT_REQUEST,
                Notification.status == "active",
                Notification.content["id_work_schedule"].as_string() == str(schedule_id),
                Notification.content["work_day"].as_string() == request.work_day.isoformat(),
            )
            .limit(1)
        )
        if pending_res.scalar_one_or_none() is not None:
            raise AttendanceAdjustmentDuplicatePendingError(
                "Đã có yêu cầu điều chỉnh chấm công đang chờ duyệt cho ca này."
            )

        content = {
            **request.model_dump(mode="json"),
            "id_work_schedule": str(schedule_id),
            "name_shift": shift_name,
            "name_staff": staff.full_name,
        }
        title = "Yêu cầu điều chỉnh chấm công"
        created_at = now_local()

        # B2: Chỉ tạo duy nhất 1 bản ghi ATTENDANCE_ADJUSTMENT_REQUEST cho Manager (không tạo bản ghi thứ 2)
        adjustment_request = Notification(
            id_staff=staff.id,
            id_manager=id_manager,
            title=title,
            content=content,
            created_at=created_at,
            notification_type=settings.ATTENDANCE_ADJUSTMENT_REQUEST
        )
        self.db.add(adjustment_request)
        await self.db.commit()
        await self.db.refresh(adjustment_request)
        return adjustment_request

    async def create_notification_request_join(self, id_staff, manager_id, fullname, avatar):
        content = {
            "name_staff": fullname,
            "avatar_staff": avatar,
        }
        notification = Notification(
            id_staff=id_staff,
            id_manager=manager_id,
            title="Yêu cầu tham gia",
            content=content,
            created_at=now_local(),
            notification_type=settings.JOIN_COMPANY_REQUEST
        )
        self.db.add(notification)
        await self.db.commit()
        await self.db.refresh(notification)
        return notification

    async def get_manager_by_id(self, manager_id):
        result = await self.db.execute(
            select(Manager)
            .where(Manager.id == manager_id)
        )
        return result.scalar_one_or_none()

    async def get_notification(self, id_manager, id_staff):
        result = await self.db.execute(
            select(Notification)
            .where(
                Notification.id_manager == id_manager,
                Notification.id_staff == id_staff,
                Notification.notification_type.in_([
                    settings.JOIN_COMPANY_RESPONSE,
                    settings.CHANGE_LEAVE_RESPONSE,
                    settings.CHANGE_WORK_SHIFT_RESPONSE,
                    settings.ATTENDANCE_ADJUSTMENT_RESPONSE
                ]),
                or_(
                    Notification.notification_type != settings.ATTENDANCE_ADJUSTMENT_RESPONSE,
                    Notification.content["recipient"].as_string().is_distinct_from("manager")
                )
            )
        )

        return result.scalars().all()

    async def get_manager_staff(self, id_staff, id_manager):
        result = await self.db.execute(
            select(ManagerStaff)
            .where(
                ManagerStaff.id_staff == id_staff,
                ManagerStaff.id_manager == id_manager
            )
        )

        return result.scalar_one_or_none()

    async def get_manager_by_invitation_code(self, invitation_code, id_staff):
        result = await self.db.execute(
            select(ManagerStaff)
            .join(
                Manager,
                Manager.id == ManagerStaff.id_manager
            )
            .where(
                Manager.invitation_code == invitation_code,
                ManagerStaff.id_staff == id_staff
            )
        )

        return result.scalar_one_or_none()

    async def get_phone_number_by_id(self, id_account):
        result = await self.db.execute(
            select(Account.phone_number)
            .where(
                Account.id == id_account
            )
        )

        return result.scalar_one_or_none()
