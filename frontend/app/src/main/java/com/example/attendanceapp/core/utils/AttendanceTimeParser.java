package com.example.attendanceapp.core.utils;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;

/**
 * Parser thời gian chấm công dùng chung cho cả Staff và Manager:
 * - Hỗ trợ ISO-8601 không múi giờ từ Backend mới (VD: "2026-12-13T07:55:00")
 * - Hỗ trợ ISO-8601 có offset (VD: "2026-12-13T07:55:00+07:00")
 * - Hỗ trợ Unix epoch (giây/mili-giây, kiểu Number hoặc chuỗi số)
 * - Hỗ trợ chuỗi giờ thuần ("08:00:00", "08:00")
 * - Trả về null an toàn khi null / rỗng / "null".
 */
public final class AttendanceTimeParser {

    private AttendanceTimeParser() { }

    public static LocalTime parseLocalTime(Object timeObj) {
        if (timeObj == null) return null;
        if (timeObj instanceof Number) {
            long ts = ((Number) timeObj).longValue();
            if (ts > 0) {
                try {
                    Instant instant = (ts < 100_000_000_000L)
                            ? Instant.ofEpochSecond(ts)
                            : Instant.ofEpochMilli(ts);
                    return instant.atZone(ZoneId.systemDefault()).toLocalTime();
                } catch (Exception ignored) { }
            }
        }
        String s = timeObj.toString().trim();
        if (s.isEmpty() || "null".equalsIgnoreCase(s)) return null;
        try {
            if (s.matches("^\\d+(\\.\\d+)?$")) {
                double seconds = Double.parseDouble(s);
                long millis = seconds < 100_000_000_000.0 ? (long) (seconds * 1000) : (long) seconds;
                return Instant.ofEpochMilli(millis)
                        .atZone(ZoneId.systemDefault())
                        .toLocalTime();
            }
            if (s.contains("T")) {
                try {
                    return LocalDateTime.parse(s).toLocalTime();
                } catch (Exception ignored) {
                    return OffsetDateTime.parse(s)
                            .atZoneSameInstant(ZoneId.systemDefault())
                            .toLocalTime();
                }
            }
            return LocalTime.parse(s);
        } catch (Exception e) {
            try {
                if (s.length() >= 5) {
                    return LocalTime.parse(s.substring(0, 5));
                }
            } catch (Exception ignored) { }
            return null;
        }
    }
}

