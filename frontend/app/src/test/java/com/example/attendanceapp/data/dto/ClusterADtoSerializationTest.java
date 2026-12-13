package com.example.attendanceapp.data.dto;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import com.example.attendanceapp.data.dto.request.staff.ChangeShiftRequest;
import com.example.attendanceapp.data.dto.response.BaseListResponse;
import com.example.attendanceapp.data.dto.response.attendance.AttendanceRecordItemResponse;
import com.example.attendanceapp.data.dto.response.attendance.AttendanceRecordPageResponse;
import com.example.attendanceapp.data.dto.response.shift.ShiftItemResponse;
import com.example.attendanceapp.data.dto.response.staff.StaffWorkScheduleResponse;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;

import org.junit.Test;

import java.lang.reflect.Type;

/**
 * Kiểm chứng serialization/deserialization DTO Cụm A bằng JSON mẫu thật
 * sinh trực tiếp từ Backend chạy trên MySQL 8.0 local.
 */
public class ClusterADtoSerializationTest {

    private final Gson gson = new Gson();

    // ---------- F1: ChangeShiftRequest ----------
    @Test
    public void f1_changeShiftRequest_serializesExact4FieldsWithoutExtraKeys() {
        ChangeShiftRequest req = new ChangeShiftRequest(
                "d0b9e8ed-6996-438e-9fbb-55b5c11017a9",
                "e51ef764-bba8-475a-a4ec-1f6f7dc40b27",
                "2026-12-13",
                "Xin doi sang ca chieu"
        );
        // Kiểm tra cả setter cũng không tạo field trùng hoặc field thừa
        req.setCurrentShiftId("d0b9e8ed-6996-438e-9fbb-55b5c11017a9");

        String json = gson.toJson(req);
        JsonObject obj = gson.fromJson(json, JsonObject.class);

        assertEquals(4, obj.size());
        assertEquals("d0b9e8ed-6996-438e-9fbb-55b5c11017a9", obj.get("id_work_shift_current").getAsString());
        assertEquals("e51ef764-bba8-475a-a4ec-1f6f7dc40b27", obj.get("id_work_shift_change").getAsString());
        assertEquals("2026-12-13", obj.get("workday").getAsString());
        assertEquals("Xin doi sang ca chieu", obj.get("reason").getAsString());
        assertFalse(obj.has("id_work_shift_cur"));
    }

    @Test
    public void f1_changeShiftRequest_roundTripDeserializeWithoutGsonCrash() {
        String raw = "{"
                + "\"id_work_shift_current\":\"d0b9e8ed-6996-438e-9fbb-55b5c11017a9\","
                + "\"id_work_shift_change\":\"e51ef764-bba8-475a-a4ec-1f6f7dc40b27\","
                + "\"workday\":\"2026-12-13\","
                + "\"reason\":\"Xin doi sang ca chieu\""
                + "}";

        ChangeShiftRequest parsed = gson.fromJson(raw, ChangeShiftRequest.class);
        assertNotNull(parsed);
        assertEquals("d0b9e8ed-6996-438e-9fbb-55b5c11017a9", parsed.getCurrentShiftId());
        assertEquals("e51ef764-bba8-475a-a4ec-1f6f7dc40b27", parsed.getTargetShiftId());
        assertEquals("2026-12-13", parsed.getWorkDay());
        assertEquals("Xin doi sang ca chieu", parsed.getReason());
    }

    // ---------- F5: AttendanceRecordItemResponse (Staff & Manager JSON thật từ BE) ----------
    @Test
    public void f5_staffAttendances_realBackendJson_deserializesWithoutNameCollision() {
        String realStaffJson = "{"
                + "\"data\":["
                + "  {"
                + "    \"id_work_schedule\":\"4b6507a6-729d-4a9f-936d-e02864b1125b\","
                + "    \"check_in_time\":\"2026-12-13T07:55:00\","
                + "    \"check_out_time\":null,"
                + "    \"workday\":\"2026-12-13\","
                + "    \"name_shift\":\"Ca sang\","
                + "    \"start_time\":\"08:00:00\","
                + "    \"end_time\":\"12:00:00\","
                + "    \"status\":\"NOT CHECKED OUT\""
                + "  },"
                + "  {"
                + "    \"id_work_schedule\":\"c21c42a8-747a-4536-830d-784c43fd7926\","
                + "    \"check_in_time\":\"2026-12-12T08:10:00\","
                + "    \"check_out_time\":\"2026-12-12T12:00:00\","
                + "    \"workday\":\"2026-12-12\","
                + "    \"name_shift\":\"Ca sang\","
                + "    \"start_time\":\"08:00:00\","
                + "    \"end_time\":\"12:00:00\","
                + "    \"status\":\"OK\""
                + "  }"
                + "],"
                + "\"total_items\":2,\"total_pages\":1,\"current_page\":1,\"size\":30"
                + "}";

        AttendanceRecordPageResponse page = gson.fromJson(realStaffJson, AttendanceRecordPageResponse.class);
        assertNotNull(page);
        assertEquals(2, page.getTotalItems());
        assertEquals(2, page.getData().size());

        AttendanceRecordItemResponse openRec = page.getData().get(0);
        assertEquals("4b6507a6-729d-4a9f-936d-e02864b1125b", openRec.getWorkScheduleId());
        assertEquals("Ca sang", openRec.getShiftName());
        assertEquals("2026-12-13T07:55:00", openRec.getCheckInTimeString());
        assertNull(openRec.getCheckOutTime());
        assertEquals("NOT CHECKED OUT", openRec.getStatus());

        AttendanceRecordItemResponse okRec = page.getData().get(1);
        assertEquals("2026-12-12T08:10:00", okRec.getCheckInTimeString());
        assertEquals("2026-12-12T12:00:00", okRec.getCheckOutTimeString());
        assertEquals("OK", okRec.getStatus());
    }

    @Test
    public void f5_managerAttendances_realBackendJson_deserializesWithoutNameCollision() {
        String realManagerJson = "{"
                + "\"data\":["
                + "  {"
                + "    \"id_work_schedule\":\"4b6507a6-729d-4a9f-936d-e02864b1125b\","
                + "    \"check_in_time\":\"2026-12-13T07:55:00\","
                + "    \"check_out_time\":null,"
                + "    \"workday\":\"2026-12-13\","
                + "    \"name_shift\":\"Ca sang\","
                + "    \"start_time\":\"08:00:00\","
                + "    \"end_time\":\"12:00:00\","
                + "    \"status\":\"NOT CHECKED OUT\","
                + "    \"id_staff\":\"9826e516-b93b-41a4-b8a5-8b29d77694ff\","
                + "    \"name_staff\":\"Nguyen Van An\","
                + "    \"avatar\":\"https://cdn.example/s1.png\""
                + "  }"
                + "],"
                + "\"total_items\":1,\"total_pages\":1,\"current_page\":1,\"size\":100"
                + "}";

        AttendanceRecordPageResponse page = gson.fromJson(realManagerJson, AttendanceRecordPageResponse.class);
        assertNotNull(page);
        assertEquals(1, page.getData().size());

        AttendanceRecordItemResponse item = page.getData().get(0);
        assertEquals("4b6507a6-729d-4a9f-936d-e02864b1125b", item.getWorkScheduleId());
        assertEquals("9826e516-b93b-41a4-b8a5-8b29d77694ff", item.getStaffId());
        assertEquals("Nguyen Van An", item.getStaffName());
        assertEquals("Ca sang", item.getShiftName());
        assertEquals("https://cdn.example/s1.png", item.getAvatar());
        assertEquals("2026-12-13T07:55:00", item.getCheckInTimeString());
        assertNull(item.getCheckOutTime());
    }

    // ---------- F4: GET /staffs/me/work-schedules & GET /shifts JSON thật từ BE ----------
    @Test
    public void f4_staffWorkSchedules_realBackendJson_deserializesShiftIdAndGps() {
        String realScheduleJson = "{"
                + "\"data\":[{"
                + "  \"workday\":\"2026-12-13\","
                + "  \"workshits\":[{"
                + "    \"id_work_schedule\":\"81322f17-ee5f-42ef-8662-bff2f235ac3b\","
                + "    \"id_work_shift\":\"d0b9e8ed-6996-438e-9fbb-55b5c11017a9\","
                + "    \"name_shift\":\"Ca sang\","
                + "    \"start_time\":\"08:00:00\","
                + "    \"end_time\":\"12:00:00\","
                + "    \"allowed_check_in_time\":\"07:30:00\","
                + "    \"check_in_radius\":150.0,"
                + "    \"latitude\":21.0285,"
                + "    \"longitude\":105.854"
                + "  }]"
                + "}]"
                + "}";

        Type listType = new TypeToken<BaseListResponse<StaffWorkScheduleResponse>>() {}.getType();
        BaseListResponse<StaffWorkScheduleResponse> resp = gson.fromJson(realScheduleJson, listType);
        assertNotNull(resp);
        assertEquals(1, resp.getData().size());

        StaffWorkScheduleResponse.ShiftInfo info = resp.getData().get(0).getShifts().get(0);
        assertEquals("81322f17-ee5f-42ef-8662-bff2f235ac3b", info.getWorkScheduleId());
        assertEquals("d0b9e8ed-6996-438e-9fbb-55b5c11017a9", info.getShiftId());
        assertEquals("07:30:00", info.getAllowedCheckInTime());
        assertEquals(150.0, info.getCheckInRadius(), 0.001);
        assertEquals(21.0285, info.getLatitude(), 0.0001);
        assertEquals(105.854, info.getLongitude(), 0.001);
    }

    @Test
    public void f4_staffShifts_realBackendJson_deserializesActiveShifts() {
        String realShiftsJson = "{"
                + "\"data\":["
                + "  {"
                + "    \"id\":\"d0b9e8ed-6996-438e-9fbb-55b5c11017a9\","
                + "    \"name\":\"Ca sang\","
                + "    \"start_time\":\"08:00:00\","
                + "    \"end_time\":\"12:00:00\","
                + "    \"allowed_check_in_time\":\"07:30:00\","
                + "    \"check_in_radius\":150.0,"
                + "    \"longitude\":105.854,"
                + "    \"latitude\":21.0285,"
                + "    \"status\":\"active\""
                + "  },"
                + "  {"
                + "    \"id\":\"e51ef764-bba8-475a-a4ec-1f6f7dc40b27\","
                + "    \"name\":\"Ca chieu\","
                + "    \"start_time\":\"13:30:00\","
                + "    \"end_time\":\"17:30:00\","
                + "    \"allowed_check_in_time\":\"13:00:00\","
                + "    \"check_in_radius\":150.0,"
                + "    \"longitude\":105.854,"
                + "    \"latitude\":21.0285,"
                + "    \"status\":\"active\""
                + "  }"
                + "]"
                + "}";

        Type listType = new TypeToken<BaseListResponse<ShiftItemResponse>>() {}.getType();
        BaseListResponse<ShiftItemResponse> resp = gson.fromJson(realShiftsJson, listType);
        assertNotNull(resp);
        assertEquals(2, resp.getData().size());
        assertEquals("d0b9e8ed-6996-438e-9fbb-55b5c11017a9", resp.getData().get(0).getId());
        assertEquals("Ca chieu", resp.getData().get(1).getName());
    }
}
