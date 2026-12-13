import secrets

from fastapi import HTTPException, WebSocketDisconnect

from app.websocket.staff import websocket_staff
from core.redis_custom import redis_client
from core.time_utils import to_aware_local
from repositories.manager_repository import (
    ApprovalRequestConflictError,
    ApprovalRequestNotFoundError,
    AttendanceAdjustmentConflictError,
    AttendanceAdjustmentNotFoundError,
    AttendanceAdjustmentValidationError,
    ManagerRepository,
)
from schemas.account import MessageResponse
from schemas.manager import CreateProfileRequest, ProfileResponse, UpdateProfileRequest, NotificationResponse, \
    ListNotificationResponse, InvitationCodeResponse, ShiftChangeRequest, LeaveDayRequest, JoinRequest, \
    ListStaffByCompany, StaffByCompany, AttendanceAdjustmentRequest


class ManagerService:

    def __init__(self, repository: ManagerRepository):
        self.repository = repository

    async def create_profile(self,request: CreateProfileRequest ,id_account: str ) -> ProfileResponse:
        new_profile = await self.repository.create_profile(request.fullName,request.gender,request.avatar,request.date,id_account,request.company)
        if new_profile is None :
            raise HTTPException(409 ,'Hồ sơ đã được tạo')

        return  ProfileResponse(
            fullName= new_profile.full_name,
            gender = new_profile.gender ,
            status= new_profile.status ,
            avatar= new_profile.avatar,
            date= new_profile.date_of_birth,
            company = new_profile.company
        )

    async def get_profile(self,id_account: str ) -> ProfileResponse:

        profile = await self.repository.get_profile_by_id_account(
            id_account
        )

        if profile is None:
            raise HTTPException(
                status_code=404,
                detail="Hồ sơ chưa được tạo"
            )

        return ProfileResponse(
            fullName=profile.full_name,
            gender=profile.gender,
            status=profile.status,
            avatar=profile.avatar,
            date=profile.date_of_birth,
            company = profile.company
        )

    async def get_staffs(self, id_account: str) -> ListStaffByCompany:
        manager = await self.repository.get_profile_by_id_account(id_account)
        if manager is None:
            raise HTTPException(404, "Not found Manager in the system")

        staffs = await self.repository.get_staffs(manager.id)

        return ListStaffByCompany(
            data=[
                StaffByCompany(
                    id_staff=staff.id,
                    name_staff=staff.full_name,
                    position=position or "",
                    date_of_birth=staff.date_of_birth,
                    gender=staff.gender,
                    status=staff.status,
                    avatar=staff.avatar or "",
                )
                for staff, position in staffs
            ]
        )

    async def update_profile(self,request: UpdateProfileRequest,id_account: str) -> ProfileResponse:

        profile = await self.repository.update_profile(
            request.full_name,
            request.gender,
            request.avatar,
            request.date,
            id_account ,
            request.company
        )

        if profile is None:
            raise HTTPException(
                status_code=404,
                detail="Hồ sơ chưa được tạo"
            )

        return ProfileResponse(
            fullName=profile.full_name,
            gender=profile.gender,
            status=profile.status,
            avatar=profile.avatar,
            date=profile.date_of_birth ,
            company=profile.company
        )

    async def get_notification(self,id_account )->ListNotificationResponse:
        manager = await self.repository.get_profile_by_id_account(id_account)
        if manager is None :
            raise HTTPException(404, "Not found Manager in the system")

        notifications = await self.repository.get_notification(manager.id)
        # cần lấy ra tên nhân viên từ id nhân viên trong notification ( Join )
        result = [
            NotificationResponse(
                id_staff = staff.id ,
                avatar_send_person = staff.avatar,
                send_person = staff.full_name,
                content=notification.content,
                send_at=to_aware_local(notification.created_at),
                notification_type= notification.notification_type ,
                status = notification.status ,
                phone_number= phone_number
            )
            for notification, staff , phone_number in notifications
        ]

        return ListNotificationResponse(
            notifications = result
        )

    async def get_invitation_code(self, id_account, expires_in: int) -> InvitationCodeResponse:
        manager = await self.repository.get_profile_by_id_account(id_account)
        if manager is None:
            raise HTTPException(404, "Not found Manager in the system")

        otp = None
        for _ in range(20):
            candidate = str(secrets.randbelow(1000000)).zfill(6)
            stored = await redis_client.set(f"invite:{candidate}", str(manager.id), ex=expires_in, nx=True)
            if stored:
                otp = candidate
                break

        if otp is None:
            raise HTTPException(503, "Unable to generate invitation code, please try again")

        return InvitationCodeResponse(
            OTP=otp,
            expires_in=expires_in
        )
    # Status = True mà Approve thành công thì message ="Update Successful" và reason sẽ rỗng
    # Status = True mà Approve thất bại thì message ="Update Failed" và reason sẽ rỗng
    # Status = False thì message sẽ rỗng  và reason sẽ ko rỗng
    async def handle_shift_change_request(self, request: ShiftChangeRequest, id_account):
        manager = await self.repository.get_profile_by_id_account(id_account)
        if manager is None:
            raise HTTPException(404, "Not found Manager")
        staff = await self.repository.get_staff_by_manager(manager.id, request.id_staff)
        if staff is None:
            raise HTTPException(404, "Staff not in Company")

        current_shift = await self.repository.get_work_shift_by_id(
            request.id_work_shift_cur,
            id_manager=manager.id,
        )
        change_shift = await self.repository.get_work_shift_by_id(
            request.id_work_shift_change,
            id_manager=manager.id,
        )
        if current_shift is None or change_shift is None:
            raise HTTPException(404, "Work shift not found")

        try:
            notification, message = await self.repository.resolve_shift_change_request(
                id_manager=manager.id,
                id_staff=request.id_staff,
                id_work_shift_cur=request.id_work_shift_cur,
                id_work_shift_change=request.id_work_shift_change,
                workday=request.workday,
                approved=request.status,
                reason=request.reason,
                name_work_shift_cur=current_shift.name,
                name_work_shift_change=change_shift.name,
            )
        except ApprovalRequestNotFoundError as exc:
            raise HTTPException(404, str(exc)) from exc
        except ApprovalRequestConflictError as exc:
            raise HTTPException(409, str(exc)) from exc

        try:
            await websocket_staff.send_to_staff(
                staff.id_staff,
                {
                    "status": request.status,
                    "message": message,
                    "Message": message,
                    "type": notification.notification_type,
                    "Type": notification.notification_type,
                    "NameWorkShiftCur": current_shift.name,
                    "NameWorkShiftChange": change_shift.name,
                    "workday": str(request.workday),
                    "created_at": to_aware_local(notification.created_at).isoformat(),
                    "reason": request.reason or "",
                }
            )
        except (WebSocketDisconnect, OSError):
            pass

        return MessageResponse(message=message or "Rejected")

    async def handle_leave_request(self, request: LeaveDayRequest, id_account):
        manager = await self.repository.get_profile_by_id_account(id_account)
        if manager is None:
            raise HTTPException(404, "Not found Manager")
        staff = await self.repository.get_staff_by_manager(manager.id, request.id_staff)
        if staff is None:
            raise HTTPException(404, "Staff not in Company")

        shift_off = await self.repository.get_work_shift_by_id(
            request.id_work_shift_off,
            id_manager=manager.id,
        )
        if shift_off is None:
            raise HTTPException(404, "Work shift not found")

        try:
            notification, message = await self.repository.resolve_leave_request(
                id_manager=manager.id,
                id_staff=request.id_staff,
                id_work_shift_off=request.id_work_shift_off,
                workday_off=request.workday_off,
                approved=request.status,
                reason=request.reason,
                name_shift_off=shift_off.name,
            )
        except ApprovalRequestNotFoundError as exc:
            raise HTTPException(404, str(exc)) from exc
        except ApprovalRequestConflictError as exc:
            raise HTTPException(409, str(exc)) from exc

        try:
            await websocket_staff.send_to_staff(
                staff.id_staff,
                {
                    "status": request.status,
                    "message": message,
                    "Message": message,
                    "type": notification.notification_type,
                    "Type": notification.notification_type,
                    "NameWorkShiftOff": shift_off.name,
                    "workday": str(request.workday_off),
                    "created_at": to_aware_local(notification.created_at).isoformat(),
                    "reason": request.reason or "",
                }
            )
        except (WebSocketDisconnect, OSError):
            pass

        return MessageResponse(message=message or "Rejected")

    async def handle_attendance_adjustment_request(
        self, request: AttendanceAdjustmentRequest, id_account
    ) -> MessageResponse:
        approved = getattr(request, "status", None)
        if not isinstance(approved, bool):
            raise HTTPException(422, "Cần có status để đồng ý hoặc từ chối yêu cầu điều chỉnh chấm công.")

        manager = await self.repository.get_profile_by_id_account(id_account)
        if manager is None:
            raise HTTPException(404, "Not found Manager")

        try:
            notification = await self.repository.resolve_attendance_adjustment_request(
                id_manager=manager.id,
                id_staff=request.id_staff,
                id_work_shift=request.id_work_shift,
                work_day=request.work_day,
                approved=approved,
                reason=getattr(request, "reason", None),
            )
        except AttendanceAdjustmentNotFoundError as exc:
            raise HTTPException(404, str(exc)) from exc
        except AttendanceAdjustmentConflictError as exc:
            raise HTTPException(409, str(exc)) from exc
        except AttendanceAdjustmentValidationError as exc:
            raise HTTPException(422, str(exc)) from exc

        content = notification.content
        try:
            await websocket_staff.send_to_staff(
                notification.id_staff,
                {
                    "message": content["message"],
                    "Message": content["message"],
                    "type": notification.notification_type,
                    "Type": notification.notification_type,
                    "id_work_schedule": content["id_work_schedule"],
                    "id_work_shift": content["id_work_shift"],
                    "workday": content["work_day"],
                    "check_in_time": content.get("check_in_time"),
                    "check_out_time": content.get("check_out_time"),
                    "status": content["status"],
                    "reason": content["reason"],
                    "created_at": to_aware_local(notification.created_at).isoformat(),
                },
            )
        except (WebSocketDisconnect, OSError):
            pass

        return MessageResponse(message=content["message"])

    async def handle_join_request(self, request: JoinRequest, id_account) -> MessageResponse:
        manager = await self.repository.get_profile_by_id_account(id_account)
        if manager is None:
            raise HTTPException(404, "Not found Manager")

        try:
            notification = await self.repository.resolve_join_request(
                id_manager=manager.id,
                id_staff=request.id_staff,
                position=request.position,
                approved=request.status,
                company_name=manager.company or "",
            )
        except ApprovalRequestNotFoundError as exc:
            raise HTTPException(404, str(exc)) from exc
        except ApprovalRequestConflictError as exc:
            raise HTTPException(409, str(exc)) from exc

        content = notification.content
        try:
            await websocket_staff.send_to_staff(
                request.id_staff,
                {
                    "type": notification.notification_type,
                    "Type": notification.notification_type,
                    "status": request.status,
                    "message": content["message"],
                    "Message": content["message"],
                    "company": content.get("company", ""),
                    "created_at": to_aware_local(notification.created_at).isoformat(),
                }
            )
        except (WebSocketDisconnect, OSError):
            pass

        return MessageResponse(message=content["message"])





