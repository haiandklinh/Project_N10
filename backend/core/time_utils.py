from datetime import date, datetime, timedelta, timezone, tzinfo
from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

from core.config import settings


def get_app_tz() -> tzinfo:
    """Return configured application timezone (default Asia/Ho_Chi_Minh, UTC+7)."""
    try:
        return ZoneInfo(settings.APP_TIMEZONE)
    except ZoneInfoNotFoundError:
        if settings.APP_TIMEZONE in ("Asia/Ho_Chi_Minh", "Asia/Saigon"):
            return timezone(timedelta(hours=7))
        return timezone.utc


def now_local_aware() -> datetime:
    """Current wall-clock time as timezone-aware datetime in APP_TIMEZONE (+07:00)."""
    return datetime.now(get_app_tz())


def now_local() -> datetime:
    """Current wall-clock time as naive datetime in APP_TIMEZONE (for MySQL DATETIME columns)."""
    return now_local_aware().replace(tzinfo=None)


def today_local() -> date:
    """Current calendar date in APP_TIMEZONE."""
    return now_local_aware().date()


def to_naive_local(dt: datetime | None) -> datetime | None:
    """Convert datetime to naive local time (APP_TIMEZONE) — serializes as ISO without offset."""
    if dt is None:
        return None
    if dt.tzinfo is not None:
        return dt.astimezone(get_app_tz()).replace(tzinfo=None)
    return dt


def to_aware_local(dt: datetime | None) -> datetime | None:
    """Convert datetime to timezone-aware local time (APP_TIMEZONE) — serializes with +07:00."""
    if dt is None:
        return None
    tz = get_app_tz()
    if dt.tzinfo is not None:
        return dt.astimezone(tz)
    return dt.replace(tzinfo=tz)

