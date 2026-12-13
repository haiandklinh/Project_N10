package com.example.attendanceapp.ui.employee.history;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.time.LocalTime;

public class EmployeeHistoryParseTimeTest {

    @Test
    public void parseTime_readsRealBackendNaiveIsoAndHandlesNull() {
        assertEquals(LocalTime.of(7, 55, 0), EmployeeHistoryFragment.parseTime("2026-12-13T07:55:00"));
        assertEquals(LocalTime.of(12, 5, 0), EmployeeHistoryFragment.parseTime("2026-12-11T12:05:00"));
        assertEquals(LocalTime.of(8, 0), EmployeeHistoryFragment.parseTime("08:00:00"));
        assertNull(EmployeeHistoryFragment.parseTime(null));
        assertNull(EmployeeHistoryFragment.parseTime(""));
    }
}

