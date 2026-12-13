package com.example.attendanceapp.ui.employee.checkin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import com.example.attendanceapp.core.utils.AttendanceTimeParser;

import org.junit.Test;

import java.time.LocalTime;

public class EmployeeCheckInParseTimeTest {

    @Test
    public void parseTimeObject_readsRealBackendNaiveIsoOffsetEpochAndNull() {
        assertEquals(LocalTime.of(7, 55, 0), AttendanceTimeParser.parseLocalTime("2026-12-13T07:55:00"));
        assertEquals(LocalTime.of(12, 0, 0), AttendanceTimeParser.parseLocalTime("2026-12-12T12:00:00"));
        assertNotNull(AttendanceTimeParser.parseLocalTime("2026-12-13T07:55:00+07:00"));
        assertNotNull(AttendanceTimeParser.parseLocalTime(1734076500.0));
        assertEquals(LocalTime.of(8, 0, 0), AttendanceTimeParser.parseLocalTime("08:00:00"));
        assertNull(AttendanceTimeParser.parseLocalTime(null));
        assertNull(AttendanceTimeParser.parseLocalTime("null"));
        assertNull(AttendanceTimeParser.parseLocalTime(""));
    }
}
