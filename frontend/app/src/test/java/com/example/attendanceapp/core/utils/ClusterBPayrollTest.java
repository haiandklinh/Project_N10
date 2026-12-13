package com.example.attendanceapp.core.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.example.attendanceapp.data.dto.request.manager.CalculatePayrollRequest;
import com.example.attendanceapp.data.dto.response.BaseListResponse;
import com.example.attendanceapp.data.dto.response.manager.CalculatePayrollResponse;
import com.example.attendanceapp.data.dto.response.manager.StaffPayrollSummaryResponse;
import com.example.attendanceapp.data.dto.response.staff.StaffPayrollResponse;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;

import org.junit.Test;

import java.lang.reflect.Type;

/**
 * Kiểm chứng F3 (Cụm B) bằng JSON mẫu thật sinh từ Backend chạy trên MySQL 8.0 local:
 * - base_salary là đơn giá 1 ca, KHÔNG bị nhân 2 lần.
 * - Tổng thực nhận = base_salary * số ca + thưởng - phạt; phát hiện tổng âm (< 0).
 * - Cả Manager & Staff đọc đúng total_bonus và total_deduction thật từ BE.
 */
public class ClusterBPayrollTest {

    private final Gson gson = new Gson();

    @Test
    public void f3_payrollCalculator_usesSingleShiftRate_neverDoubleMultiplies() {
        double unitShiftRate = 200_000.0;
        int shiftsCount = 20;
        double bonus = 500_000.0;
        double deduction = 150_000.0;

        double baseShiftPay = PayrollCalculator.calculateBaseShiftPay(unitShiftRate, shiftsCount);
        long total = PayrollCalculator.calculateTotalSalary(unitShiftRate, shiftsCount, bonus, deduction);

        assertEquals(4_000_000.0, baseShiftPay, 0.001);
        assertEquals(4_350_000L, total);
        // Bảo đảm tuyệt đối không bị lỗi cũ (nhân 2 lần thành 200,000 * 20 * 20 = 80,000,000)
        assertNotEquals(80_350_000L, total);
        assertFalse(PayrollCalculator.isNegativeTotal(unitShiftRate, shiftsCount, bonus, deduction));

        // Request gửi lên BE phải mang đúng đơn giá 1 ca (200,000), không phải tích 4,000,000
        CalculatePayrollRequest req = new CalculatePayrollRequest("e1caf951-469b-4837-9152-de59cddd220a", unitShiftRate);
        JsonObject reqJson = gson.fromJson(gson.toJson(req), JsonObject.class);
        assertEquals(200_000.0, reqJson.get("base_salary").getAsDouble(), 0.001);
    }

    @Test
    public void f3_payrollCalculator_detectsNegativeAndAllowsZero() {
        assertEquals(0L, PayrollCalculator.calculateTotalSalary(200_000, 1, 0, 200_000));
        assertFalse(PayrollCalculator.isNegativeTotal(200_000, 1, 0, 200_000));

        // Kịch bản thật từ test MySQL: 200k * 2 + 500k - 1,200k = -300k -> âm
        assertEquals(-300_000L, PayrollCalculator.calculateTotalSalary(200_000, 2, 500_000, 1_200_000));
        assertTrue(PayrollCalculator.isNegativeTotal(200_000, 2, 500_000, 1_200_000));
    }

    @Test
    public void f3_managerPayrollSummaryAndCalculate_realBackendJson_matchesFormula() {
        String realSummaryJson = "{"
                + "\"id_staff\":\"e1caf951-469b-4837-9152-de59cddd220a\","
                + "\"number_of_work_shifts\":2,"
                + "\"total_bonus\":500000.0,"
                + "\"total_deduction\":1200000.0,"
                + "\"shifts\":["
                + "  {\"id_attendance\":\"c35b53dc-6771-4c04-b161-6c76f4dcc202\",\"work_day\":\"2026-12-11\",\"shift_name\":\"Ca sang\",\"check_in_time\":\"2026-12-11T07:58:00\",\"check_out_time\":\"2026-12-11T12:05:00\",\"status\":\"OK\"},"
                + "  {\"id_attendance\":\"ffd8dfa8-4c21-4117-a694-1e5e5bc91126\",\"work_day\":\"2026-12-12\",\"shift_name\":\"Ca sang\",\"check_in_time\":\"2026-12-12T08:10:00\",\"check_out_time\":\"2026-12-12T12:00:00\",\"status\":\"OK\"}"
                + "],"
                + "\"bonuses\":[{\"id_bonus\":\"07be78f5-e465-4fec-bdbb-c9e0349a46ef\",\"bonus_amount\":500000.0,\"reason\":\"Thuong KPI\",\"note\":\"Thang 12\"}],"
                + "\"deductions\":[{\"id_deduction\":\"c6766282-f75f-42f4-b853-bf682dbf5274\",\"amount\":1200000.0,\"deduction_type\":\"PENALTY\",\"reason\":\"Vi pham noi quy\",\"created_at\":\"2026-12-14T00:42:39\"}]"
                + "}";

        StaffPayrollSummaryResponse summary = gson.fromJson(realSummaryJson, StaffPayrollSummaryResponse.class);
        assertNotNull(summary);
        assertEquals(2, summary.getNumberOfWorkShifts());
        assertEquals(500_000.0, summary.getTotalBonus(), 0.001);
        assertEquals(1_200_000.0, summary.getTotalDeduction(), 0.001);

        // Với đơn giá 200k/ca -> tổng âm (-300k), app phát hiện đúng để cảnh báo (BE cũng trả 400)
        assertTrue(PayrollCalculator.isNegativeTotal(
                200_000, summary.getNumberOfWorkShifts(), summary.getTotalBonus(), summary.getTotalDeduction()
        ));

        // Với đơn giá 500k/ca -> khớp 100% response POST /managers/me/payrolls từ BE thật
        String realCalcJson = "{"
                + "\"id_payroll\":\"ca3ec098-2808-4d2a-88a9-1871536b2efb\","
                + "\"id_staff\":\"e1caf951-469b-4837-9152-de59cddd220a\","
                + "\"name_staff\":\"Nguyen Van An\","
                + "\"base_salary\":500000.0,"
                + "\"number_of_work_shifts\":2,"
                + "\"total_bonus\":500000.0,"
                + "\"total_deduction\":1200000.0,"
                + "\"total_salary\":300000.0,"
                + "\"status\":\"PENDING\","
                + "\"time_create\":\"2026-12-14T00:42:39\""
                + "}";
        CalculatePayrollResponse calcResp = gson.fromJson(realCalcJson, CalculatePayrollResponse.class);
        assertNotNull(calcResp);
        assertEquals(500_000.0, calcResp.getBaseSalary(), 0.001);
        assertEquals(2, calcResp.getNumberOfWorkShifts());
        assertEquals(500_000.0, calcResp.getTotalBonus(), 0.001);
        assertEquals(1_200_000.0, calcResp.getTotalDeduction(), 0.001);

        long expectedTotal = PayrollCalculator.calculateTotalSalary(
                calcResp.getBaseSalary(),
                calcResp.getNumberOfWorkShifts(),
                calcResp.getTotalBonus(),
                calcResp.getTotalDeduction()
        );
        assertEquals(300_000L, expectedTotal);
        assertEquals(expectedTotal, Math.round(calcResp.getTotalSalary()));
    }

    @Test
    public void f3_staffPayrollHistory_realBackendJson_displaysExactShiftPayBonusAndDeduction() {
        String realStaffPayrollsJson = "{"
                + "\"data\":[{"
                + "  \"id_payroll\":\"ca3ec098-2808-4d2a-88a9-1871536b2efb\","
                + "  \"id_manager\":\"fb10499c-ff2e-4f15-a2ce-11c9b0266dff\","
                + "  \"name_company\":\"Cong Ty A\","
                + "  \"name_manager\":\"Quan Ly Mot\","
                + "  \"base_salary\":500000.0,"
                + "  \"number_of_work_shifts\":2,"
                + "  \"total_bonus\":500000.0,"
                + "  \"total_deduction\":1200000.0,"
                + "  \"total_salary\":300000.0,"
                + "  \"status\":\"PENDING\","
                + "  \"time_create\":\"2026-12-14T00:42:39\""
                + "}]"
                + "}";

        Type listType = new TypeToken<BaseListResponse<StaffPayrollResponse>>() {}.getType();
        BaseListResponse<StaffPayrollResponse> resp = gson.fromJson(realStaffPayrollsJson, listType);
        assertNotNull(resp);
        assertEquals(1, resp.getData().size());

        StaffPayrollResponse item = resp.getData().get(0);
        double baseShiftPay = PayrollCalculator.calculateBaseShiftPay(item.getBaseSalary(), item.getNumberOfWorkShifts());
        assertEquals(500_000.0, item.getBaseSalary(), 0.001);
        assertEquals(1_000_000.0, baseShiftPay, 0.001);
        assertEquals(500_000.0, item.getTotalBonus(), 0.001);
        assertEquals(1_200_000.0, item.getTotalDeduction(), 0.001);
        assertEquals(300_000.0, baseShiftPay + item.getTotalBonus() - item.getTotalDeduction(), 0.001);
        assertEquals(300_000.0, item.getTotalSalary(), 0.001);
    }
}
