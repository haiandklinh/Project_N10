package com.example.attendanceapp.ui.manager.attendance_history;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.time.LocalTime;

public class ManagerAttendanceHistoryParseTimeTest {

    @Test
    public void parseTime_readsRealBackendNaiveIsoAndOtherFormats() {
        assertEquals(LocalTime.of(7, 55, 0), ManagerAttendanceHistoryViewModel.parseTime("2026-12-13T07:55:00"));
        assertEquals(LocalTime.of(12, 0, 0), ManagerAttendanceHistoryViewModel.parseTime("2026-12-12T12:00:00"));
        assertNotNull(ManagerAttendanceHistoryViewModel.parseTime("2026-12-13T07:55:00+07:00"));
        assertEquals(LocalTime.of(8, 0), ManagerAttendanceHistoryViewModel.parseTime("08:00:00"));
        assertNull(ManagerAttendanceHistoryViewModel.parseTime(null));
        assertNull(ManagerAttendanceHistoryViewModel.parseTime(""));
    }
}

