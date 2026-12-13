package com.example.attendanceapp.ui.manager.home;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.time.LocalTime;

public class ManagerHomeParseTimeTest {

    @Test
    public void parseTime_readsRealBackendNaiveIsoDatetime() {
        assertEquals(LocalTime.of(7, 55, 0), ManagerHomeViewModel.parseTime("2026-12-13T07:55:00"));
        assertEquals(LocalTime.of(8, 10, 0), ManagerHomeViewModel.parseTime("2026-12-12T08:10:00"));
        assertEquals(LocalTime.of(12, 5, 0), ManagerHomeViewModel.parseTime("2026-12-11T12:05:00"));
    }

    @Test
    public void parseTime_readsOffsetIsoPlainTimeEpochAndNullSafely() {
        assertNotNull(ManagerHomeViewModel.parseTime("2026-12-13T07:55:00+07:00"));
        assertEquals(LocalTime.of(8, 0, 0), ManagerHomeViewModel.parseTime("08:00:00"));
        assertEquals(LocalTime.of(17, 30), ManagerHomeViewModel.parseTime("17:30"));
        assertNotNull(ManagerHomeViewModel.parseTime(1734076500.0));
        assertNull(ManagerHomeViewModel.parseTime(null));
        assertNull(ManagerHomeViewModel.parseTime(""));
        assertNull(ManagerHomeViewModel.parseTime("null"));
    }
}

