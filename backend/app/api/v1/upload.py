from fastapi import APIRouter, Depends, File, HTTPException, UploadFile
from fastapi.concurrency import run_in_threadpool

from app.api.deps import get_current_account
from core.cloudinary_custom import cloud_service

router = APIRouter(prefix="/upload", tags=["Upload"])

MAX_UPLOAD_BYTES = 5 * 1024 * 1024  # 5 MB
ALLOWED_CONTENT_TYPES = {"image/jpeg", "image/jpg", "image/png", "image/webp"}


def _is_valid_image_magic(data: bytes) -> bool:
    """Kiểm tra chữ ký byte thật (magic bytes) cho JPEG, PNG, WEBP — chặn SVG/HTML/file giả mạo."""
    if len(data) < 12:
        return False
    # JPEG: FF D8 FF
    if data[:3] == b"\xff\xd8\xff":
        return True
    # PNG: 89 50 4E 47 0D 0A 1A 0A
    if data[:8] == b"\x89PNG\r\n\x1a\n":
        return True
    # WEBP: RIFF....WEBP
    if data[:4] == b"RIFF" and data[8:12] == b"WEBP":
        return True
    return False


@router.post("", summary="Upload image to Cloudinary")
async def upload_image(
    file: UploadFile = File(...),
    id_account=Depends(get_current_account),
):
    content_type = (file.content_type or "").lower().split(";")[0].strip()
    if content_type not in ALLOWED_CONTENT_TYPES:
        raise HTTPException(
            status_code=400,
            detail="Chỉ chấp nhận file ảnh định dạng JPEG, PNG hoặc WEBP",
        )

    contents = await file.read(MAX_UPLOAD_BYTES + 1)
    if not contents:
        raise HTTPException(status_code=400, detail="File ảnh rỗng")
    if len(contents) > MAX_UPLOAD_BYTES:
        raise HTTPException(status_code=413, detail="Kích thước ảnh không được vượt quá 5MB")
    if not _is_valid_image_magic(contents):
        raise HTTPException(
            status_code=400,
            detail="Nội dung file không phải ảnh JPEG, PNG hoặc WEBP hợp lệ",
        )

    try:
        result = await run_in_threadpool(
            cloud_service.upload_image_bytes,
            contents,
            file.filename or "avatar.jpg",
        )
        return {
            "success": True,
            "url": result["url"],
            "public_id": result["public_id"],
        }
    except HTTPException:
        raise
    except Exception as e:
        raise HTTPException(status_code=500, detail=f"Lỗi upload ảnh: {str(e)}")
