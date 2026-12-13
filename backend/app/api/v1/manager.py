from datetime import date, time
from typing import Optional
from uuid import UUID

from fastapi import APIRouter, Depends, Query

from app.api.deps import get_attendance_service, get_current_account, get_manager_service
from schemas.attendance import ListManagerAttendanceRecordResponse
from schemas.manager import ProfileResponse, CreateProfileRequest, UpdateProfileRequest, NotificationResponse, \
    ListNotificationResponse, InvitationCodeResponse, ShiftChangeRequest, LeaveDayRequest, JoinRequest, \
    ListStaffByCompany, AttendanceAdjustmentRequest

router = APIRouter(
    prefix="/managers",
    tags=["Manager"]
)


@router.post('/profile',response_model=ProfileResponse)
async def create_profile(request: CreateProfileRequest ,
    service =Depends(get_manager_service),
    id_account = Depends(get_current_account)) :
    return await service.create_profile(request,id_account)


@router.get('/profile', response_model=ProfileResponse)
async def get_profile(
    service=Depends(get_manager_service),
    id_account=Depends(get_current_account)
):
    return await service.get_profile(id_account)


@router.patch('/profile', response_model=ProfileResponse)
async def update_profile(
    request: UpdateProfileRequest,
    service=Depends(get_manager_service),
    id_account=Depends(get_current_account)
):
    return await service.update_profile(request, id_account)

@router.get('/me/notifications',response_model=ListNotificationResponse)
async def get_notification(
    id_account = Depends(get_current_account),
    service = Depends(get_manager_service)
) :
    return await service.get_notification(id_account)

@router.get('/invitation-code', response_model=InvitationCodeResponse)
async def get_invitation_code(
    expires_in: int = Query(..., ge=60, le=86400, description="Thời gian hiệu lực mã mời (giây)"),
    id_account=Depends(get_current_account),
    service=Depends(get_manager_service)
):
    return await service.get_invitation_code(id_account, expires_in)

# Quản lý xử lý yêu cầu đổi ca
@router.patch("/shift-change-requests")
async def handle_shift_change_request(
    request: ShiftChangeRequest ,
    service=Depends(get_manager_service),
    id_account=Depends(get_current_account)
):
    return await service.handle_shift_change_request(request,id_account)


# Quản lý xử lý yêu cầu nghỉ phép
@router.patch("/leave-requests")
async def handle_leave_request(
    request :LeaveDayRequest,
    service=Depends(get_manager_service),
    id_account=Depends(get_current_account)
):
    return await service.handle_leave_request(request,id_account)


# Quản lý xử lý yêu cầu tham gia
@router.patch("/join-requests")
async def handle_join_request(
    request : JoinRequest ,
    service=Depends(get_manager_service),
    id_account=Depends(get_current_account)
):
    return await service.handle_join_request(request,id_account)


# Quản lý xử lý yêu cầu điều chỉnh chấm công
#Nếu từ chối thì gửi thông báo về realtime ( nếu đang online ) , ngoài ra thì cũng lưu vào notification để lúc nhân viên xem thông báo thì biết ( ATTENDANCE_ADJUSTMENT_RESPONSE=ATTENDANCE_ADJUSTMENT_RESPONSE)
#Nếu đồng ý thì chỉ cần đưa cái status trong attendance_record  về OK và cũng bắn realtime thông báo cho nhân viên nếu đang onl , lưu vào notification để nhân viên xem lúc sau
@router.patch("/attendance-adjustment-requests")
async def handle_attendance_adjustment_request(
    request: AttendanceAdjustmentRequest,
    service=Depends(get_manager_service),
    id_account=Depends(get_current_account)
):
    return await service.handle_attendance_adjustment_request(request, id_account)


#Lấy danh sách nhân viên công ty
@router.get("/staffs",response_model=ListStaffByCompany)
async def get_staffs(
    service=Depends(get_manager_service),
    id_account=Depends(get_current_account)
):
    return await service.get_staffs(id_account)


@router.get("/me/attendances", response_model=ListManagerAttendanceRecordResponse)
async def get_manager_attendances(
    id_staff: Optional[UUID] = Query(None, description="Lọc theo mã nhân viên"),
    start_date: Optional[date] = Query(None, description="Ngày bắt đầu (YYYY-MM-DD)"),
    end_date: Optional[date] = Query(None, description="Ngày kết thúc (YYYY-MM-DD)"),
    status: Optional[str] = Query(None, description="Lọc theo trạng thái chấm công"),
    page: int = Query(1, ge=1, description="Trang hiện tại"),
    size: int = Query(30, ge=1, le=100, description="Số lượng bản ghi trên một trang"),
    id_account=Depends(get_current_account),
    service=Depends(get_attendance_service),
):
    return await service.get_manager_attendance_records(
        id_account=id_account,
        id_staff=id_staff,
        start_date=start_date,
        end_date=end_date,
        status=status,
        page=page,
        size=size,
    )

