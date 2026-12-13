from fastapi import WebSocket, WebSocketDisconnect


class ConnectionStaff:
    """In-memory WebSocket connection registry for staff members.

    Deployment constraint (#27): requires running a single Uvicorn worker
    (`--workers 1`). Scale-out across multiple workers requires Redis Pub/Sub.
    """

    def __init__(self):
        self.connections: dict = {}

    async def connect(self, staff_id, websocket: WebSocket):
        await websocket.accept()
        self.connections[staff_id] = websocket

    def disconnect(self, staff_id, websocket: WebSocket | None = None):
        current = self.connections.get(staff_id)
        if current is None:
            return
        if websocket is None or current is websocket:
            del self.connections[staff_id]

    async def send_to_staff(self, staff_id, message):
        websocket = self.connections.get(staff_id)
        if websocket is None:
            return
        try:
            await websocket.send_json(message)
        except (WebSocketDisconnect, RuntimeError, OSError):
            self.disconnect(staff_id, websocket)


websocket_staff = ConnectionStaff()