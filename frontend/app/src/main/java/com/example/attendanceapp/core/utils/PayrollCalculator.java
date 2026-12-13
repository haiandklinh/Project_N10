package com.example.attendanceapp.core.utils;

/**
 * Công thức tính lương thống nhất với Backend:
 * - base_salary: đơn giá của MỘT ca làm việc (VNĐ/ca).
 * - Lương theo ca = base_salary * số ca làm việc.
 * - Tổng thực lĩnh = round(base_salary * số ca + thưởng - phạt).
 * - Nếu tổng thực lĩnh < 0, Backend sẽ từ chối với HTTP 400.
 */
public final class PayrollCalculator {

    private PayrollCalculator() { }

    public static double calculateBaseShiftPay(double unitRatePerShift, int shiftsCount) {
        if (unitRatePerShift <= 0 || shiftsCount <= 0) {
            return 0.0;
        }
        return unitRatePerShift * shiftsCount;
    }

    public static long calculateTotalSalary(
            double unitRatePerShift,
            int shiftsCount,
            double totalBonus,
            double totalDeduction
    ) {
        double raw = unitRatePerShift * Math.max(0, shiftsCount) + totalBonus - totalDeduction;
        return Math.round(raw);
    }

    public static boolean isNegativeTotal(
            double unitRatePerShift,
            int shiftsCount,
            double totalBonus,
            double totalDeduction
    ) {
        return calculateTotalSalary(unitRatePerShift, shiftsCount, totalBonus, totalDeduction) < 0;
    }
}

