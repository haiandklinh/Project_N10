from datetime import date, datetime
from uuid import UUID

from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from core.config import settings
from core.time_utils import now_local, to_naive_local
from models.account import Account
from models.attendance_record import AttendanceRecord
from models.manager import Manager
from models.manager_staff import ManagerStaff
from models.notification import Notification
from models.staff import Staff
from models.work_schedule import WorkSchedule
from models.work_shift import WorkShift
import secrets


class AttendanceAdjustmentNotFoundError(Exception):
    pass


class AttendanceAdjustmentConflictError(Exception):
    pass


class AttendanceAdjustmentValidationError(Exception):
    pass


class ApprovalRequestNotFoundError(Exception):
    pass


class ApprovalRequestConflictError(Exception):
    pass


def _parse_iso_datetime(value) -> datetime | None:
    if value is None:
        return None
    if isinstance(value, datetime):
        return to_naive_local(value)
    if isinstance(value, str) and value.strip():
        return to_naive_local(datetime.fromisoformat(value.strip()))
    return None


class ManagerRepository:
    def __init__(self, db: AsyncSession):
        self.db = db

    async def get_profile_by_id_account(self, id_account):
        result = await self.db.execute(
            select(Manager)
            .where(Manager.id_account == id_account)
        )

        return result.scalar_one_or_none()

    async def get_staffs(self, id_manager):
        result = await self.db.execute(
            select(Staff, ManagerStaff.position)
            .join(ManagerStaff, ManagerStaff.id_staff == Staff.id)
            .where(ManagerStaff.id_manager == id_manager)
        )

        return result.all()

    async def create_profile(self, fullName, gender, avatar, date, id_account, company):
        result = await self.get_profile_by_id_account(id_account)
        if result is not None:
            return None

        while True:
            invitation_code = secrets.randbelow(900000) + 100000

            result = await self.db.execute(
                select(Manager).where(
                    Manager.invitation_code == invitation_code
                )
            )

            if result.scalar_one_or_none() is None:
                break

        manager = Manager(
            invitation_code=invitation_code,
            full_name=fullName,
            company=company,
            date_of_birth=date,
            gender=gender,
            avatar=avatar,
            id_account=id_account
        )

        self.db.add(manager)
        await self.db.commit()
        await self.db.refresh(manager)

        return manager

    async def update_profile(self, full_name, gender, avatar, date, id_account, company):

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
        if company is not None:
            profile.company = company

        await self.db.commit()
        await self.db.refresh(profile)

        return profile

    async def get_notification(self, id_manager):
        result = await self.db.execute(
            select(Notification, Staff,Account.phone_number)
            .join(Staff,
                  Staff.id == Notification.id_staff)
            .join(Account,
                  Account.id ==Staff.id_account)
            .where(
                Notification.id_manager == id_manager,
                Notification.notification_type.in_([
                    settings.JOIN_COMPANY_REQUEST,
                    settings.CHANGE_LEAVE_REQUEST,
                    settings.CHANGE_WORK_SHIFT_REQUEST,
                    settings.ATTENDANCE_ADJUSTMENT_REQUEST
                ])
            )
        )

        return result.all()

    async def get_staff_by_manager(self, id_manager, id_staff):
        result = await self.db.execute(
            select(ManagerStaff)
            .where(ManagerStaff.id_manager == id_manager,
                   ManagerStaff.id_staff == id_staff)
        )
        return result.scalar_one_or_none()

    async def get_work_shift_by_id(self, id_work_shift, id_manager=None, active_only: bool = True):
        conditions = [WorkShift.id == id_work_shift]
        if id_manager is not None:
            conditions.append(WorkShift.id_manager == id_manager)
        if active_only:
            conditions.append(WorkShift.status == "active")
        result = await self.db.execute(
            select(WorkShift).where(*conditions)
        )
        return result.scalar_one_or_none()

    async def resolve_shift_change_request(
        self,
        id_manager: UUID,
        id_staff: UUID,
        id_work_shift_cur: UUID,
        id_work_shift_change: UUID,
        workday: date,
        approved: bool,
        reason: str | None,
        name_work_shift_cur: str,
        name_work_shift_change: str,
    ) -> tuple[Notification, str]:
        req_res = await self.db.execute(
            select(Notification)
            .where(
                Notification.id_manager == id_manager,
                Notification.id_staff == id_staff,
                Notification.notification_type == settings.CHANGE_WORK_SHIFT_REQUEST,
                Notification.status == "active",
                Notification.content["id_work_shift_cur"].as_string() == str(id_work_shift_cur),
                Notification.content["id_work_shift_change"].as_string() == str(id_work_shift_change),
                Notification.content["workday"].as_string() == workday.isoformat(),
            )
            .order_by(Notification.created_at.desc())
            .with_for_update()
        )
        pending_requests = req_res.scalars().all()
        if not pending_requests:
            raise ApprovalRequestNotFoundError("Không tìm thấy yêu cầu đổi ca đang chờ xử lý.")

        message = ""
        if approved:
            sch_res = await self.db.execute(
                select(WorkSchedule)
                .join(WorkShift, WorkSchedule.id_work_shift == WorkShift.id)
                .where(
                    WorkSchedule.id_staff == id_staff,
                    WorkSchedule.id_work_shift == id_work_shift_cur,
                    WorkSchedule.work_day == workday,
                    WorkSchedule.status == True,
                    WorkShift.id_manager == id_manager,
                )
                .with_for_update()
            )
            work_schedule = sch_res.scalar_one_or_none()
            if work_schedule is None:
                raise ApprovalRequestNotFoundError("Không tìm thấy lịch làm việc hiện tại để đổi ca.")

            if id_work_shift_change != id_work_shift_cur:
                dup_res = await self.db.execute(
                    select(WorkSchedule.id)
                    .where(
                        WorkSchedule.id_staff == id_staff,
                        WorkSchedule.id_work_shift == id_work_shift_change,
                        WorkSchedule.work_day == workday,
                        WorkSchedule.status == True,
                    )
                    .limit(1)
                )
                if dup_res.scalar_one_or_none() is not None:
                    raise ApprovalRequestConflictError("Nhân viên đã có lịch ở ca đích này.")

            work_schedule.id_work_shift = id_work_shift_change
            message = "Update Successful"

        new_status = "APPROVED" if approved else "REJECTED"
        for req_notif in pending_requests:
            req_notif.status = new_status

        content = {
            "status": approved,
            "message": message,
            "reason": reason if reason is not None else "",
            "name_work_shift_cur": name_work_shift_cur,
            "name_work_shift_change": name_work_shift_change,
            "workday": workday.isoformat(),
        }
        response_notif = Notification(
            id_staff=id_staff,
            id_manager=id_manager,
            title="Thông báo về yêu cầu xin đổi ca",
            content=content,
            created_at=now_local(),
            notification_type=settings.CHANGE_WORK_SHIFT_RESPONSE,
        )
        self.db.add(response_notif)
        await self.db.commit()
        await self.db.refresh(response_notif)
        return response_notif, message

    async def resolve_leave_request(
        self,
        id_manager: UUID,
        id_staff: UUID,
        id_work_shift_off: UUID,
        workday_off: date,
        approved: bool,
        reason: str | None,
        name_shift_off: str,
    ) -> tuple[Notification, str]:
        req_res = await self.db.execute(
            select(Notification)
            .where(
                Notification.id_manager == id_manager,
                Notification.id_staff == id_staff,
                Notification.notification_type == settings.CHANGE_LEAVE_REQUEST,
                Notification.status == "active",
                Notification.content["id_work_shift_off"].as_string() == str(id_work_shift_off),
                Notification.content["work_day_off"].as_string() == workday_off.isoformat(),
            )
            .order_by(Notification.created_at.desc())
            .with_for_update()
        )
        pending_requests = req_res.scalars().all()
        if not pending_requests:
            raise ApprovalRequestNotFoundError("Không tìm thấy đơn xin nghỉ phép đang chờ xử lý.")

        message = ""
        if approved:
            sch_res = await self.db.execute(
                select(WorkSchedule)
                .join(WorkShift, WorkSchedule.id_work_shift == WorkShift.id)
                .where(
                    WorkSchedule.id_staff == id_staff,
                    WorkSchedule.id_work_shift == id_work_shift_off,
                    WorkSchedule.work_day == workday_off,
                    WorkSchedule.status == True,
                    WorkShift.id_manager == id_manager,
                )
                .with_for_update()
            )
            work_schedule = sch_res.scalar_one_or_none()
            if work_schedule is None:
                raise ApprovalRequestNotFoundError("Không tìm thấy lịch làm việc để duyệt nghỉ phép.")

            work_schedule.status = False
            message = "Update Successful"

        new_status = "APPROVED" if approved else "REJECTED"
        for req_notif in pending_requests:
            req_notif.status = new_status

        content = {
            "status": approved,
            "message": message,
            "reason": reason if reason is not None else "",
            "name_work_shift_off": name_shift_off,
            "workday": workday_off.isoformat(),
        }
        response_notif = Notification(
            id_staff=id_staff,
            id_manager=id_manager,
            title="Thông báo về yêu cầu xin nghỉ",
            content=content,
            created_at=now_local(),
            notification_type=settings.CHANGE_LEAVE_RESPONSE,
        )
        self.db.add(response_notif)
        await self.db.commit()
        await self.db.refresh(response_notif)
        return response_notif, message

    async def resolve_join_request(
        self,
        id_manager: UUID,
        id_staff: UUID,
        position: str | None,
        approved: bool,
        company_name: str,
    ) -> Notification:
        req_res = await self.db.execute(
            select(Notification)
            .where(
                Notification.id_manager == id_manager,
                Notification.id_staff == id_staff,
                Notification.notification_type == settings.JOIN_COMPANY_REQUEST,
                Notification.status == "active",
            )
            .order_by(Notification.created_at.desc())
            .with_for_update()
        )
        pending_requests = req_res.scalars().all()
        if not pending_requests:
            raise ApprovalRequestNotFoundError("Không tìm thấy yêu cầu gia nhập đang chờ xử lý.")

        existing_ms = await self.get_staff_by_manager(id_manager, id_staff)
        if existing_ms is not None:
            if approved and hasattr(existing_ms, "status") and existing_ms.status != "active":
                existing_ms.status = "active"
                existing_ms.position = position
                if hasattr(existing_ms, "joined_at"):
                    existing_ms.joined_at = now_local()
                if hasattr(existing_ms, "left_at"):
                    existing_ms.left_at = None
            else:
                raise ApprovalRequestConflictError("Staff is in company")
        elif approved:
            new_staff = ManagerStaff(
                id_manager=id_manager,
                id_staff=id_staff,
                position=position,
            )
            self.db.add(new_staff)

        new_status = "APPROVED" if approved else "REJECTED"
        for req_notif in pending_requests:
            req_notif.status = new_status

        company_label = company_name or "công ty"
        message = (
            f"Yêu cầu gia nhập {company_label} đã được phê duyệt."
            if approved
            else f"Yêu cầu gia nhập {company_label} đã bị từ chối."
        )
        response_notif = Notification(
            id_staff=id_staff,
            id_manager=id_manager,
            title="Phản hồi yêu cầu gia nhập công ty",
            content={
                "status": approved,
                "message": message,
                "company": company_name or "",
                "position": position or "",
            },
            created_at=now_local(),
            notification_type=settings.JOIN_COMPANY_RESPONSE,
        )
        self.db.add(response_notif)
        await self.db.commit()
        await self.db.refresh(response_notif)
        return response_notif

    async def resolve_attendance_adjustment_request(
        self,
        id_manager: UUID,
        id_staff: UUID,
        id_work_shift: UUID,
        work_day: date,
        approved: bool,
        reason: str | None,
    ) -> Notification:
        result = await self.db.execute(
            select(WorkSchedule.id)
            .join(WorkShift, WorkSchedule.id_work_shift == WorkShift.id)
            .where(
                WorkSchedule.id_staff == id_staff,
                WorkSchedule.id_work_shift == id_work_shift,
                WorkSchedule.work_day == work_day,
                WorkShift.id_manager == id_manager,
            )
        )
        schedule_ids = [str(schedule_id) for schedule_id in result.scalars()]
        if not schedule_ids:
            raise AttendanceAdjustmentNotFoundError("Không tìm thấy lịch làm việc tương ứng với yêu cầu.")

        result = await self.db.execute(
            select(Notification)
            .where(
                Notification.id_manager == id_manager,
                Notification.id_staff == id_staff,
                Notification.notification_type == settings.ATTENDANCE_ADJUSTMENT_REQUEST,
                Notification.status == "active",
                Notification.content["id_work_schedule"].as_string().in_(schedule_ids),
                Notification.content["work_day"].as_string() == work_day.isoformat(),
            )
            .order_by(Notification.id)
            .limit(2)
            .with_for_update()
        )
        adjustments = result.scalars().all()
        if not adjustments:
            raise AttendanceAdjustmentNotFoundError("Không tìm thấy yêu cầu điều chỉnh chấm công đang chờ xử lý.")
        if len(adjustments) > 1:
            raise AttendanceAdjustmentConflictError("Có nhiều yêu cầu điều chỉnh đang chờ cho ca này.")

        adjustment = adjustments[0]
        id_work_schedule = UUID(adjustment.content["id_work_schedule"])
        proposed_in = _parse_iso_datetime(adjustment.content.get("check_in_time"))
        proposed_out = _parse_iso_datetime(adjustment.content.get("check_out_time"))
        applied_in: datetime | None = proposed_in
        applied_out: datetime | None = proposed_out

        if approved:
            result = await self.db.execute(
                select(AttendanceRecord)
                .join(WorkSchedule, AttendanceRecord.id_work_schedule == WorkSchedule.id)
                .join(WorkShift, WorkSchedule.id_work_shift == WorkShift.id)
                .where(
                    WorkSchedule.id == id_work_schedule,
                    WorkSchedule.id_staff == id_staff,
                    WorkSchedule.id_work_shift == id_work_shift,
                    WorkSchedule.work_day == work_day,
                    WorkShift.id_manager == id_manager,
                )
                .limit(2)
            )
            records = result.scalars().all()
            if len(records) > 1:
                raise AttendanceAdjustmentConflictError("Lịch làm việc có nhiều bản ghi chấm công.")

            if not records:
                # Quên check-in hoàn toàn -> tạo mới AttendanceRecord nếu yêu cầu cung cấp đủ 2 giờ (#12)
                if proposed_in is None or proposed_out is None:
                    raise AttendanceAdjustmentValidationError(
                        "Chưa có bản ghi chấm công cho ca này, yêu cầu cần đủ cả giờ check-in và giờ check-out."
                    )
                if proposed_out <= proposed_in:
                    raise AttendanceAdjustmentValidationError("Giờ check-out phải sau giờ check-in.")
                new_record = AttendanceRecord(
                    id_work_schedule=id_work_schedule,
                    check_in_time=proposed_in,
                    check_out_time=proposed_out,
                    status="OK",
                )
                self.db.add(new_record)
                applied_in = proposed_in
                applied_out = proposed_out
            else:
                record = records[0]
                final_in = proposed_in if proposed_in is not None else record.check_in_time
                final_out = proposed_out if proposed_out is not None else record.check_out_time
                if final_in is None or final_out is None:
                    raise AttendanceAdjustmentValidationError(
                        "Bản ghi chấm công thiếu giờ check-in hoặc check-out sau khi điều chỉnh."
                    )
                if final_out <= final_in:
                    raise AttendanceAdjustmentValidationError("Giờ check-out phải sau giờ check-in.")
                record.check_in_time = final_in
                record.check_out_time = final_out
                record.status = "OK"
                applied_in = final_in
                applied_out = final_out

        adjustment.status = "APPROVED" if approved else "REJECTED"
        message = (
            "Yêu cầu điều chỉnh chấm công đã được đồng ý."
            if approved else "Yêu cầu điều chỉnh chấm công đã bị từ chối."
        )
        notification = Notification(
            id_staff=adjustment.id_staff,
            id_manager=id_manager,
            title="Phản hồi yêu cầu điều chỉnh chấm công",
            content={
                "id_work_schedule": str(id_work_schedule),
                "id_work_shift": str(id_work_shift),
                "work_day": work_day.isoformat(),
                "check_in_time": applied_in.isoformat() if applied_in is not None else None,
                "check_out_time": applied_out.isoformat() if applied_out is not None else None,
                "status": approved,
                "message": message,
                "reason": reason or "",
            },
            created_at=now_local(),
            notification_type=settings.ATTENDANCE_ADJUSTMENT_RESPONSE,
        )
        self.db.add(notification)
        await self.db.commit()
        await self.db.refresh(notification)
        return notification

    async def add_staff_in_company_by_manager(self, manager_id, id_staff, position):
        new_staff = ManagerStaff(
            id_manager=manager_id,
            id_staff=id_staff,
            position=position,
        )
        self.db.add(new_staff)
        await self.db.commit()
        await self.db.refresh(new_staff)


