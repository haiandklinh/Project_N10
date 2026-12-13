from fastapi import WebSocket, WebSocketDisconnect


class ConnectionManager:
    """In-memory WebSocket connection registry for managers.

    Deployment constraint (#27): requires running a single Uvicorn worker
    (`--workers 1`). Scale-out across multiple workers requires Redis Pub/Sub.
    """

    def __init__(self):
        self.connections: dict = {}

    async def connect(self, manager_id, websocket: WebSocket):
        await websocket.accept()
        self.connections[manager_id] = websocket

    def disconnect(self, manager_id, websocket: WebSocket | None = None):
        current = self.connections.get(manager_id)
        if current is None:
            return
        if websocket is None or current is websocket:
            del self.connections[manager_id]

    async def send_to_manager(self, manager_id, message):
        websocket = self.connections.get(manager_id)
        if websocket is None:
            return
        try:
            await websocket.send_json(message)
        except (WebSocketDisconnect, RuntimeError, OSError):
            self.disconnect(manager_id, websocket)


websocket_manager = ConnectionManager()