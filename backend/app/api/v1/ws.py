from fastapi import APIRouter, HTTPException, WebSocket, WebSocketDisconnect

from app.api.deps import security
from app.websocket.manager import websocket_manager
from app.websocket.staff import websocket_staff
from core.config import SessionLocal
from core.security import verify_token
from repositories.manager_repository import ManagerRepository
from repositories.staff_repository import StaffRepository

router = APIRouter(
    tags=["Websocket"]
)


async def _authenticate_websocket(websocket: WebSocket):
    try:
        credentials = await security(websocket)
        return verify_token(credentials.credentials)
    except HTTPException:
        await websocket.close(code=1008)
        return None


@router.websocket("/ws/manager/notifications")
async def manager_notification_websocket(websocket: WebSocket):
    account_id = await _authenticate_websocket(websocket)
    if account_id is None:
        return

    # Short-lived DB session: release connection back to the pool before accepting WS.
    async with SessionLocal() as db:
        manager_repo = ManagerRepository(db)
        manager = await manager_repo.get_profile_by_id_account(account_id)
        manager_id = manager.id if manager is not None else None

    if manager_id is None:
        await websocket.close(code=1008)
        return

    await websocket_manager.connect(manager_id, websocket)

    try:
        while True:
            await websocket.receive_text()
    except WebSocketDisconnect:
        pass
    finally:
        websocket_manager.disconnect(manager_id, websocket)


@router.websocket("/ws/staff/notifications")
async def staff_notification_websocket(websocket: WebSocket):
    account_id = await _authenticate_websocket(websocket)
    if account_id is None:
        return

    # Short-lived DB session: release connection back to the pool before accepting WS.
    async with SessionLocal() as db:
        staff_repo = StaffRepository(db)
        staff = await staff_repo.get_profile_by_id_account(account_id)
        staff_id = staff.id if staff is not None else None

    if staff_id is None:
        await websocket.close(code=1008)
        return

    await websocket_staff.connect(staff_id, websocket)

    try:
        while True:
            await websocket.receive_text()
    except WebSocketDisconnect:
        pass
    finally:
        websocket_staff.disconnect(staff_id, websocket)
