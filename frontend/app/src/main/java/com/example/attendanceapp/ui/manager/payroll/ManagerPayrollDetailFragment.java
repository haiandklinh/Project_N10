package com.example.attendanceapp.ui.manager.payroll;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.RadioGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.attendanceapp.R;
import com.example.attendanceapp.core.utils.AvatarLoader;
import com.example.attendanceapp.core.utils.ColorUtil;
import com.example.attendanceapp.core.utils.PayrollCalculator;
import com.example.attendanceapp.data.dto.request.manager.CalculatePayrollRequest;
import com.example.attendanceapp.data.dto.request.manager.CreateBonusRequest;
import com.example.attendanceapp.data.dto.request.manager.CreateDeductionRequest;
import com.example.attendanceapp.data.dto.response.BaseListResponse;
import com.example.attendanceapp.data.dto.response.manager.CalculatePayrollResponse;
import com.example.attendanceapp.data.dto.response.manager.StaffPayrollSummaryResponse;
import com.example.attendanceapp.databinding.DialogAddSalaryAdjustmentBinding;
import com.example.attendanceapp.databinding.FragmentManagerPayrollDetailBinding;
import com.example.attendanceapp.databinding.ItemSalaryAdjustmentBinding;
import com.example.attendanceapp.domain.model.AttendanceStatus;
import com.example.attendanceapp.domain.model.WeekDay;
import com.example.attendanceapp.domain.repository.ManagerRepository;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.text.DecimalFormat;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.inject.Inject;

import dagger.hilt.android.AndroidEntryPoint;
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers;
import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.disposables.CompositeDisposable;
import io.reactivex.rxjava3.schedulers.Schedulers;

@AndroidEntryPoint
public class ManagerPayrollDetailFragment extends Fragment {

    private FragmentManagerPayrollDetailBinding binding;
    private ManagerPayrollCalendarAdapter calendarAdapter;
    private AdjustmentAdapter adjustmentAdapter;
    private final CompositeDisposable disposables = new CompositeDisposable();

    private String staffId = "";
    private String staffName = "";
    private String staffCode = "";
    private String staffAvatar = "";
    private String staffPosition = "";

    private int targetMonth = 0;
    private int targetYear = 0;

    // Đơn giá cho MỘT ca làm việc (base_salary theo đúng quy ước Backend)
    private double currentShiftRate = 0;
    private int lastShiftsCount = 0;
    private double lastTotalBonus = 0;
    private double lastTotalDeduction = 0;
    private String currentPayrollStatus = "";

    private final Map<LocalDate, List<StaffPayrollSummaryResponse.ShiftItem>> shiftMap = new HashMap<>();

    @Inject
    ManagerRepository managerRepository;

    private static class PayrollCombinedData {
        final StaffPayrollSummaryResponse summary;
        final BaseListResponse<CalculatePayrollResponse> history;

        PayrollCombinedData(StaffPayrollSummaryResponse summary, BaseListResponse<CalculatePayrollResponse> history) {
            this.summary = summary;
            this.history = history;
        }
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        binding = FragmentManagerPayrollDetailBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        if (getArguments() != null) {
            staffId = getArguments().getString("staff_id", "");
            staffName = getArguments().getString("staff_name", "");
            staffCode = getArguments().getString("staff_code", "");
            staffAvatar = getArguments().getString("staff_avatar", "");
            staffPosition = getArguments().getString("staff_position", "");
            targetMonth = getArguments().getInt("month", 0);
            targetYear = getArguments().getInt("year", 0);
        }

        if (targetMonth <= 0 || targetYear <= 0) {
            LocalDate now = LocalDate.now();
            targetMonth = now.getMonthValue();
            targetYear = now.getYear();
        }

        setupToolbar();
        setupViews();
        setupListeners();
        loadPayrollDetail();
    }

    private void setupToolbar() {
        binding.toolbarApp.setOnBackClickListener(() -> {
            requireActivity().getOnBackPressedDispatcher().onBackPressed();
        });
        binding.toolbarApp.setTitle("Chi tiết tính lương");
    }

    private void setupViews() {
        binding.tvDetailName.setText(staffName.isEmpty() ? "Nhân viên" : staffName);
        binding.tvDetailCode.setText("Mã: " + (staffCode.isEmpty() ? "NV" : staffCode));
        binding.tvDetailPosition.setText("Vị trí: " + (staffPosition.isEmpty() ? "Nhân sự" : staffPosition));
        binding.tvPayrollStatus.setText("Trạng thái: Chưa chốt");
        binding.tvPayrollStatus.setTextColor(ColorUtil.getThemeColor(requireContext(), R.attr.colorAttendanceNotChecked));
        AvatarLoader.loadAvatar(requireContext(), staffAvatar, binding.ivAvatar);

        adjustmentAdapter = new AdjustmentAdapter();
        binding.rvAdjustments.setLayoutManager(new LinearLayoutManager(getContext()));
        binding.rvAdjustments.setAdapter(adjustmentAdapter);
    }

    private void loadPayrollDetail() {
        if (staffId == null || staffId.isEmpty()) {
            Toast.makeText(getContext(), "Không tìm thấy mã nhân viên", Toast.LENGTH_SHORT).show();
            return;
        }

        if (binding != null) {
            binding.btnConfirmSalary.setEnabled(false);
        }

        Single<StaffPayrollSummaryResponse> summarySingle = managerRepository.getStaffPayrollSummary(staffId)
                .subscribeOn(Schedulers.io());

        Single<BaseListResponse<CalculatePayrollResponse>> historySingle = managerRepository.getPayrollHistory(staffId)
                .onErrorReturnItem(new BaseListResponse<>())
                .subscribeOn(Schedulers.io());

        disposables.add(
                Single.zip(summarySingle, historySingle, PayrollCombinedData::new)
                        .observeOn(AndroidSchedulers.mainThread())
                        .subscribe(
                                combined -> {
                                    if (binding == null) return;
                                    binding.btnConfirmSalary.setEnabled(true);
                                    bindCombinedData(combined.summary, combined.history);
                                },
                                error -> {
                                    if (binding == null) return;
                                    binding.btnConfirmSalary.setEnabled(true);
                                    Toast.makeText(getContext(), "Lỗi tải dữ liệu bảng lương: " + error.getMessage(), Toast.LENGTH_SHORT).show();
                                }
                        )
        );
    }

    private void bindCombinedData(StaffPayrollSummaryResponse summary, BaseListResponse<CalculatePayrollResponse> history) {
        if (summary == null || binding == null) return;

        int shiftsCount = summary.getNumberOfWorkShifts();
        double totalBonus = summary.getTotalBonus();
        double totalDeduction = summary.getTotalDeduction();
        double totalHours = 0;

        if (summary.getShifts() != null) {
            for (StaffPayrollSummaryResponse.ShiftItem shift : summary.getShifts()) {
                totalHours += calculateWorkedHours(shift);
            }
        }

        CalculatePayrollResponse latestOverall = null;
        CalculatePayrollResponse latestForMonth = null;
        if (history != null && history.getData() != null && !history.getData().isEmpty()) {
            latestOverall = getLatestPayroll(history.getData());
            latestForMonth = getLatestPayrollForMonth(history.getData(), targetYear, targetMonth);
        }

        boolean hasUnpaidWork = shiftsCount > 0 || totalBonus > 0 || totalDeduction > 0;
        double shiftRate;
        double finalSalary;
        String status;

        if (!hasUnpaidWork && latestForMonth != null) {
            // Đã chốt toàn bộ công/thưởng/phạt trong tháng -> hiển thị trực tiếp bảng lương từ backend
            shiftRate = latestForMonth.getBaseSalary();
            shiftsCount = latestForMonth.getNumberOfWorkShifts();
            totalBonus = latestForMonth.getTotalBonus();
            totalDeduction = latestForMonth.getTotalDeduction();
            finalSalary = latestForMonth.getTotalSalary();
            status = latestForMonth.getStatus();
        } else {
            // Đang có ca/thưởng/phạt chưa chốt (hoặc tháng này chưa có bảng lương)
            if (currentShiftRate > 0) {
                shiftRate = currentShiftRate;
            } else if (latestOverall != null && latestOverall.getBaseSalary() > 0) {
                shiftRate = latestOverall.getBaseSalary();
            } else {
                shiftRate = getShiftRateFromManagerConfig();
            }
            finalSalary = PayrollCalculator.calculateTotalSalary(shiftRate, shiftsCount, totalBonus, totalDeduction);
            status = (!hasUnpaidWork && latestOverall != null) ? latestOverall.getStatus() : "";
        }

        currentShiftRate = shiftRate;
        lastShiftsCount = shiftsCount;
        lastTotalBonus = totalBonus;
        lastTotalDeduction = totalDeduction;
        currentPayrollStatus = status;

        // Thống kê làm việc
        binding.rowShifts.tvStatTitle.setText("Số ca làm");
        binding.rowShifts.tvStatValue.setText(shiftsCount + " ca");

        binding.rowPaidLeave.tvStatTitle.setText("Đơn giá 1 ca (Chạm sửa)");
        binding.rowPaidLeave.tvStatValue.setText(shiftRate > 0 ? formatCurrency(shiftRate) + "/ca" : "0đ (Chạm để nhập)");

        binding.rowUnpaidLeave.tvStatTitle.setText("Tổng giờ làm");
        binding.rowUnpaidLeave.tvStatValue.setText(String.format(Locale.US, "%.1f giờ", totalHours));

        double totalBaseShiftPay = PayrollCalculator.calculateBaseShiftPay(shiftRate, shiftsCount);
        binding.rowBasicSalary.tvStatTitle.setText("Lương theo ca (" + shiftsCount + " ca)");
        binding.rowBasicSalary.tvStatValue.setText(formatCurrency(totalBaseShiftPay));

        // Tổng kết
        binding.tvTotalBonus.setText("+" + formatCurrency(totalBonus));
        binding.tvTotalDeduction.setText("-" + formatCurrency(totalDeduction));
        renderFinalSalary(finalSalary);

        updateHeaderAndButton(status);

        // Thưởng & Khấu trừ
        List<AdjustmentItem> adjustmentItems = new ArrayList<>();
        if (summary.getBonuses() != null) {
            for (StaffPayrollSummaryResponse.BonusItem b : summary.getBonuses()) {
                String desc = (b.getReason() != null ? b.getReason() : "Thưởng")
                        + (b.getNote() != null && !b.getNote().isEmpty() ? " (" + b.getNote() + ")" : "");
                adjustmentItems.add(new AdjustmentItem(desc, b.getAmount(), true));
            }
        }
        if (summary.getDeductions() != null) {
            for (StaffPayrollSummaryResponse.DeductionItem d : summary.getDeductions()) {
                String desc = (d.getReason() != null ? d.getReason() : "Khấu trừ")
                        + (d.getType() != null && !d.getType().isEmpty() ? " [" + d.getType() + "]" : "");
                adjustmentItems.add(new AdjustmentItem(desc, d.getAmount(), false));
            }
        }
        adjustmentAdapter.setItems(adjustmentItems);

        // Xử lý Lịch làm việc
        buildCalendar(summary.getShifts());
    }

    private double getShiftRateFromManagerConfig() {
        try {
            SharedPreferences prefs = requireContext().getSharedPreferences("SALARY_CONFIG_PREFS", Context.MODE_PRIVATE);
            String[] keys = {"rate_parttime", "rate_morning", "rate_fulltime"};
            for (String key : keys) {
                String valStr = prefs.getString(key, null);
                if (valStr != null && !valStr.trim().isEmpty()) {
                    double rate = Double.parseDouble(valStr.replaceAll("[.,]", ""));
                    if (rate > 0) {
                        return rate;
                    }
                }
            }
        } catch (Exception ignored) {}
        return 0.0;
    }

    private CalculatePayrollResponse getLatestPayroll(List<CalculatePayrollResponse> payrolls) {
        if (payrolls == null || payrolls.isEmpty()) return null;
        CalculatePayrollResponse latest = payrolls.get(0);
        for (CalculatePayrollResponse item : payrolls) {
            if (item.getTimeCreate() != null && latest.getTimeCreate() != null) {
                if (item.getTimeCreate().compareTo(latest.getTimeCreate()) > 0) {
                    latest = item;
                }
            }
        }
        return latest;
    }

    private CalculatePayrollResponse getLatestPayrollForMonth(
            List<CalculatePayrollResponse> payrolls, int year, int month
    ) {
        if (payrolls == null || payrolls.isEmpty()) return null;
        String prefix = String.format(Locale.US, "%04d-%02d", year, month);
        CalculatePayrollResponse latest = null;
        for (CalculatePayrollResponse item : payrolls) {
            if (item == null || item.getTimeCreate() == null || !item.getTimeCreate().startsWith(prefix)) {
                continue;
            }
            if (latest == null || (latest.getTimeCreate() != null && item.getTimeCreate().compareTo(latest.getTimeCreate()) > 0)) {
                latest = item;
            }
        }
        return latest;
    }

    private void updateHeaderAndButton(String status) {
        if (binding == null) return;
        binding.tvDetailName.setText(staffName.isEmpty() ? "Nhân viên" : staffName);
        binding.tvDetailCode.setText("Mã: " + (staffCode.isEmpty() ? "NV" : staffCode));
        binding.tvDetailPosition.setText("Vị trí: " + (staffPosition.isEmpty() ? "Nhân sự" : staffPosition));

        String statusLabel = formatPayrollStatus(status);
        binding.tvPayrollStatus.setText("Trạng thái: " + (statusLabel.isEmpty() ? "Chưa chốt" : statusLabel));

        if ("PAID".equalsIgnoreCase(status) || "COMPLETED".equalsIgnoreCase(status)) {
            binding.tvPayrollStatus.setTextColor(ColorUtil.getThemeColor(requireContext(), R.attr.colorAttendancePresent));
            binding.btnConfirmSalary.setText("TÍNH LẠI & CẬP NHẬT LƯƠNG");
        } else if ("PENDING".equalsIgnoreCase(status)) {
            binding.tvPayrollStatus.setTextColor(ColorUtil.getThemeColor(requireContext(), R.attr.colorAttendanceLate));
            binding.btnConfirmSalary.setText("XÁC NHẬN & LƯU");
        } else {
            binding.tvPayrollStatus.setTextColor(ColorUtil.getThemeColor(requireContext(), R.attr.colorAttendanceNotChecked));
            binding.btnConfirmSalary.setText("XÁC NHẬN & LƯU");
        }
    }

    private void bindBackendCalculatedPayroll(CalculatePayrollResponse res) {
        if (res == null || binding == null) return;
        currentShiftRate = res.getBaseSalary();
        lastShiftsCount = res.getNumberOfWorkShifts();
        lastTotalBonus = res.getTotalBonus();
        lastTotalDeduction = res.getTotalDeduction();

        binding.rowShifts.tvStatValue.setText(lastShiftsCount + " ca");
        binding.rowPaidLeave.tvStatValue.setText(formatCurrency(currentShiftRate) + "/ca");
        double totalBaseShiftPay = PayrollCalculator.calculateBaseShiftPay(currentShiftRate, lastShiftsCount);
        binding.rowBasicSalary.tvStatTitle.setText("Lương theo ca (" + lastShiftsCount + " ca)");
        binding.rowBasicSalary.tvStatValue.setText(formatCurrency(totalBaseShiftPay));
        binding.tvTotalBonus.setText("+" + formatCurrency(lastTotalBonus));
        binding.tvTotalDeduction.setText("-" + formatCurrency(lastTotalDeduction));
        renderFinalSalary(res.getTotalSalary());

        currentPayrollStatus = res.getStatus();
        updateHeaderAndButton(res.getStatus());
    }

    private void updateCalculatedDisplay() {
        if (binding == null) return;
        binding.rowPaidLeave.tvStatValue.setText(currentShiftRate > 0
                ? formatCurrency(currentShiftRate) + "/ca"
                : "0đ (Chạm để nhập)");
        double totalBaseShiftPay = PayrollCalculator.calculateBaseShiftPay(currentShiftRate, lastShiftsCount);
        binding.rowBasicSalary.tvStatTitle.setText("Lương theo ca (" + lastShiftsCount + " ca)");
        binding.rowBasicSalary.tvStatValue.setText(formatCurrency(totalBaseShiftPay));
        long finalSalary = PayrollCalculator.calculateTotalSalary(
                currentShiftRate, lastShiftsCount, lastTotalBonus, lastTotalDeduction
        );
        renderFinalSalary(finalSalary);
    }

    private void renderFinalSalary(double finalSalary) {
        if (binding == null) return;
        binding.tvFinalSalary.setText(formatCurrency(finalSalary));
        int colorAttr = finalSalary < 0 ? R.attr.colorAttendanceAbsent : R.attr.colorPrimary;
        binding.tvFinalSalary.setTextColor(ColorUtil.getThemeColor(requireContext(), colorAttr));
    }

    private void buildCalendar(List<StaffPayrollSummaryResponse.ShiftItem> shifts) {
        shiftMap.clear();
        LocalDate now = LocalDate.now();

        if (shifts != null) {
            for (StaffPayrollSummaryResponse.ShiftItem shift : shifts) {
                if (shift.getWorkDay() != null && shift.getWorkDay().length() >= 10) {
                    try {
                        LocalDate date = LocalDate.parse(shift.getWorkDay().substring(0, 10));
                        List<StaffPayrollSummaryResponse.ShiftItem> list = shiftMap.computeIfAbsent(date, k -> new ArrayList<>());
                        list.add(shift);
                    } catch (Exception ignored) {}
                }
            }
        }

        // Tạo lưới lịch đầy đủ thứ ngày trong tháng targetMonth / targetYear
        LocalDate firstDayOfMonth = LocalDate.of(targetYear, targetMonth, 1);
        int lengthOfMonth = firstDayOfMonth.lengthOfMonth();

        // Thứ của ngày đầu tháng: 1 (T2) -> 7 (CN)
        int dayOfWeekOfFirst = firstDayOfMonth.getDayOfWeek().getValue();
        LocalDate gridStartDate = firstDayOfMonth.minusDays(dayOfWeekOfFirst - 1);

        LocalDate lastDayOfMonth = firstDayOfMonth.withDayOfMonth(lengthOfMonth);
        int dayOfWeekOfLast = lastDayOfMonth.getDayOfWeek().getValue();
        int trailingDays = (dayOfWeekOfLast == 7) ? 0 : (7 - dayOfWeekOfLast);

        int totalGridDays = (dayOfWeekOfFirst - 1) + lengthOfMonth + trailingDays;

        List<WeekDay> days = new ArrayList<>();
        for (int i = 0; i < totalGridDays; i++) {
            LocalDate d = gridStartDate.plusDays(i);
            boolean inCurrentMonth = (d.getMonthValue() == targetMonth && d.getYear() == targetYear);

            AttendanceStatus status = AttendanceStatus.NOT_CHECKED;
            if (inCurrentMonth) {
                if (shiftMap.containsKey(d)) {
                    List<StaffPayrollSummaryResponse.ShiftItem> dayShifts = shiftMap.get(d);
                    status = AttendanceStatus.PRESENT;
                    for (StaffPayrollSummaryResponse.ShiftItem s : dayShifts) {
                        String st = s.getStatus();
                        if ("LATE".equalsIgnoreCase(st) && status != AttendanceStatus.ABSENT) {
                            status = AttendanceStatus.LATE;
                        } else if ("ABSENT".equalsIgnoreCase(st)) {
                            status = AttendanceStatus.ABSENT;
                        }
                    }
                } else if (d.getDayOfWeek().getValue() == 7) {
                    status = AttendanceStatus.WEEKEND;
                }
            }

            days.add(new WeekDay(d, status, d.equals(now), inCurrentMonth));
        }

        setupCalendar(days);
    }

    private void setupCalendar(List<WeekDay> days) {
        calendarAdapter = new ManagerPayrollCalendarAdapter(days, this::updateDayNote);
        binding.rvPayrollCalendar.setLayoutManager(new GridLayoutManager(getContext(), 7));
        binding.rvPayrollCalendar.setAdapter(calendarAdapter);
    }

    private String formatCurrency(double amount) {
        if (amount == 0) return "0đ";
        DecimalFormat formatter = new DecimalFormat("#,###");
        return formatter.format((long) amount) + "đ";
    }

    private String formatPayrollStatus(String status) {
        if (status == null || status.trim().isEmpty()) return "";
        switch (status.toUpperCase(Locale.ROOT)) {
            case "PAID":
                return "Đã thanh toán";
            case "PENDING":
                return "Chờ thanh toán";
            case "APPROVED":
                return "Đã duyệt";
            default:
                return status;
        }
    }

    private void updateDayNote(WeekDay day) {
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("dd/MM/yyyy");
        binding.tvNoteSelectedDay.setText("Ngày: " + day.getDate().format(formatter));

        List<StaffPayrollSummaryResponse.ShiftItem> shifts = shiftMap.get(day.getDate());
        if (shifts != null && !shifts.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (StaffPayrollSummaryResponse.ShiftItem shift : shifts) {
                String shiftName = shift.getShiftName() != null && !shift.getShiftName().trim().isEmpty()
                        ? shift.getShiftName().trim()
                        : "Ca làm";
                String displayName = shiftName.toLowerCase(Locale.ROOT).startsWith("ca") ? shiftName : ("Ca " + shiftName);
                String inTime = formatTimeOnly(shift.getCheckInTime());
                String outTime = formatTimeOnly(shift.getCheckOutTime());

                if (sb.length() > 0) sb.append("\n");
                sb.append(displayName)
                        .append(" (").append(inTime)
                        .append(" - ").append(outTime).append(")");
            }
            binding.tvNoteShifts.setText(sb.toString());
            binding.tvNoteShifts.setTextColor(ContextCompat.getColor(requireContext(), R.color.attendance_present));
            return;
        }

        String statusText;
        int colorRes;

        switch (day.getStatus()) {
            case PRESENT:
                statusText = "Ca làm: Đã chấm công đúng giờ";
                colorRes = R.color.attendance_present;
                break;
            case LATE:
                statusText = "Ca làm: Đi muộn";
                colorRes = R.color.attendance_late;
                break;
            case ABSENT:
                statusText = "Vắng mặt không phép";
                colorRes = R.color.attendance_absent;
                break;
            case WEEKEND:
                statusText = "Ngày nghỉ tuần";
                colorRes = R.color.attendance_weekend;
                break;
            default:
                statusText = "Không có ca làm việc";
                colorRes = R.color.attendance_not_checked;
                break;
        }

        binding.tvNoteShifts.setText(statusText);
        binding.tvNoteShifts.setTextColor(ContextCompat.getColor(requireContext(), colorRes));
    }

    private String formatTimeOnly(String rawTime) {
        if (rawTime == null || rawTime.trim().isEmpty()) {
            return "--:--";
        }
        try {
            String timePart = rawTime.trim();
            if (timePart.contains("T")) {
                timePart = timePart.substring(timePart.indexOf("T") + 1);
            } else if (timePart.contains(" ")) {
                timePart = timePart.substring(timePart.indexOf(" ") + 1);
            }
            if (timePart.length() >= 5) {
                return timePart.substring(0, 5);
            }
            return timePart;
        } catch (Exception ignored) {
            return rawTime;
        }
    }

    private void setupListeners() {
        binding.btnAddAdjustment.setOnClickListener(v -> showAddAdjustmentDialog());

        binding.rowBasicSalary.getRoot().setOnClickListener(v -> showEditShiftRateDialog());
        binding.rowPaidLeave.getRoot().setOnClickListener(v -> showEditShiftRateDialog());

        binding.btnSharePayroll.setOnClickListener(v -> sharePayrollSummary());

        binding.btnConfirmSalary.setOnClickListener(v -> {
            if (staffId == null || staffId.isEmpty()) return;

            if (currentShiftRate <= 0) {
                showEditShiftRateDialog();
                Toast.makeText(getContext(), "Vui lòng nhập đơn giá 1 ca (> 0) trước khi chốt lương", Toast.LENGTH_SHORT).show();
                return;
            }

            long estimatedTotal = PayrollCalculator.calculateTotalSalary(
                    currentShiftRate, lastShiftsCount, lastTotalBonus, lastTotalDeduction
            );
            if (estimatedTotal < 0) {
                Toast.makeText(
                        getContext(),
                        "Tổng thực nhận đang âm (" + formatCurrency(estimatedTotal)
                                + "). Hệ thống không cho phép chốt bảng lương âm.",
                        Toast.LENGTH_LONG
                ).show();
                return;
            }

            new MaterialAlertDialogBuilder(requireContext())
                    .setTitle("Xác nhận tính lương")
                    .setMessage("Bạn có chắc chắn muốn chốt bảng lương cho "
                            + (staffName.isEmpty() ? "nhân viên này" : staffName)
                            + " với đơn giá " + formatCurrency(currentShiftRate) + "/ca ("
                            + lastShiftsCount + " ca), tổng thực nhận dự kiến "
                            + formatCurrency(estimatedTotal) + "?")
                    .setPositiveButton("Xác nhận", (dialog, which) -> {
                        binding.btnConfirmSalary.setEnabled(false);
                        CalculatePayrollRequest request = new CalculatePayrollRequest(staffId, currentShiftRate);
                        disposables.add(
                                managerRepository.calculatePayroll(request)
                                        .subscribeOn(Schedulers.io())
                                        .observeOn(AndroidSchedulers.mainThread())
                                        .subscribe(
                                                res -> {
                                                    if (binding == null) return;
                                                    binding.btnConfirmSalary.setEnabled(true);
                                                    bindBackendCalculatedPayroll(res);
                                                    Toast.makeText(getContext(), "Tính và lưu bảng lương thành công từ hệ thống!", Toast.LENGTH_SHORT).show();
                                                },
                                                err -> {
                                                    if (binding == null) return;
                                                    binding.btnConfirmSalary.setEnabled(true);
                                                    Toast.makeText(getContext(), "Lỗi khi chốt lương: " + err.getMessage(), Toast.LENGTH_LONG).show();
                                                }
                                        )
                        );
                    })
                    .setNegativeButton("Hủy", null)
                    .show();
        });
    }

    private void sharePayrollSummary() {
        String name = staffName.isEmpty() ? "Nhân viên" : staffName;
        String monthStr = targetMonth > 0 ? ("Tháng " + String.format(Locale.getDefault(), "%02d/%d", targetMonth, targetYear)) : "Kỳ lương hiện tại";
        double totalBaseShiftPay = PayrollCalculator.calculateBaseShiftPay(currentShiftRate, lastShiftsCount);
        String shareContent = "📋 PHIẾU TÍNH LƯƠNG NHÂN VIÊN\n"
                + "• Họ và tên: " + name + "\n"
                + "• Vị trí: " + (staffPosition.isEmpty() ? "Nhân sự" : staffPosition) + "\n"
                + "• Kỳ lương: " + monthStr + "\n"
                + "-----------------------------\n"
                + "• Đơn giá 1 ca: " + formatCurrency(currentShiftRate) + "/ca\n"
                + "• Số ca làm: " + lastShiftsCount + " ca\n"
                + "• Lương theo ca: " + formatCurrency(totalBaseShiftPay) + "\n"
                + "• Tiền thưởng: +" + formatCurrency(lastTotalBonus) + "\n"
                + "• Khấu trừ/phạt: -" + formatCurrency(lastTotalDeduction) + "\n"
                + "-----------------------------\n"
                + "💵 TỔNG THỰC NHẬN: " + binding.tvFinalSalary.getText().toString() + "\n"
                + "• Trạng thái: " + (currentPayrollStatus != null && !currentPayrollStatus.isEmpty() ? formatPayrollStatus(currentPayrollStatus) : "Chưa chốt");

        android.content.Intent sendIntent = new android.content.Intent();
        sendIntent.setAction(android.content.Intent.ACTION_SEND);
        sendIntent.putExtra(android.content.Intent.EXTRA_TEXT, shareContent);
        sendIntent.setType("text/plain");
        startActivity(android.content.Intent.createChooser(sendIntent, "Chia sẻ bảng lương qua"));
    }

    private void showEditShiftRateDialog() {
        FrameLayout container = new FrameLayout(requireContext());
        int paddingHorizontal = getResources().getDimensionPixelSize(R.dimen.spacing_l);
        int paddingTop = getResources().getDimensionPixelSize(R.dimen.spacing_m);
        container.setPadding(paddingHorizontal, paddingTop, paddingHorizontal, 0);

        TextInputLayout inputLayout = new TextInputLayout(requireContext());
        inputLayout.setHint("Đơn giá 1 ca (VNĐ/ca)");

        TextInputEditText editText = new TextInputEditText(inputLayout.getContext());
        editText.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        if (currentShiftRate > 0) {
            editText.setText(String.valueOf((long) currentShiftRate));
            if (editText.getText() != null) {
                editText.setSelection(editText.getText().length());
            }
        }
        inputLayout.addView(editText);
        container.addView(inputLayout);

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Thiết lập đơn giá theo ca")
                .setMessage("Nhập đơn giá cho MỘT ca làm việc (Tổng lương = Đơn giá × " + lastShiftsCount + " ca + Thưởng - Phạt):")
                .setView(container)
                .setPositiveButton("Áp dụng", (dialog, which) -> {
                    String input = editText.getText() != null ? editText.getText().toString().trim().replaceAll("[.,]", "") : "";
                    if (input.isEmpty()) {
                        Toast.makeText(getContext(), "Vui lòng nhập số tiền hợp lệ", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    try {
                        double enteredRate = Double.parseDouble(input);
                        if (enteredRate <= 0) {
                            Toast.makeText(getContext(), "Đơn giá ca phải lớn hơn 0", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        currentShiftRate = enteredRate;
                        updateCalculatedDisplay();
                        Toast.makeText(getContext(), "Đã cập nhật đơn giá " + formatCurrency(enteredRate) + "/ca. Nhấn 'Xác nhận & Lưu' để chốt lương.", Toast.LENGTH_SHORT).show();
                    } catch (NumberFormatException e) {
                        Toast.makeText(getContext(), "Số tiền không hợp lệ", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Hủy", null)
                .show();
    }

    private void showAddAdjustmentDialog() {
        DialogAddSalaryAdjustmentBinding dialogBinding = DialogAddSalaryAdjustmentBinding.inflate(
                LayoutInflater.from(requireContext())
        );

        AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setView(dialogBinding.getRoot())
                .create();

        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }

        dialogBinding.btnCancel.setOnClickListener(v -> dialog.dismiss());

        dialogBinding.btnSave.setOnClickListener(v -> {
            String amountStr = dialogBinding.etAdjustmentAmount.getText() != null
                    ? dialogBinding.etAdjustmentAmount.getText().toString().trim().replaceAll("[.,]", "")
                    : "";
            String reason = dialogBinding.etAdjustmentReason.getText() != null
                    ? dialogBinding.etAdjustmentReason.getText().toString().trim()
                    : "";
            String note = dialogBinding.etAdjustmentNote.getText() != null
                    ? dialogBinding.etAdjustmentNote.getText().toString().trim()
                    : "";

            if (amountStr.isEmpty() || reason.isEmpty()) {
                Toast.makeText(getContext(), "Vui lòng nhập số tiền và lý do", Toast.LENGTH_SHORT).show();
                return;
            }

            double amount;
            try {
                amount = Double.parseDouble(amountStr);
            } catch (Exception e) {
                Toast.makeText(getContext(), "Số tiền không hợp lệ", Toast.LENGTH_SHORT).show();
                return;
            }

            dialog.dismiss();

            boolean isBonus = dialogBinding.rgAdjustmentType.getCheckedRadioButtonId() == R.id.rb_bonus;

            if (isBonus) {
                CreateBonusRequest req = new CreateBonusRequest(staffId, amount, reason, note);
                disposables.add(
                        managerRepository.createBonus(req)
                                .subscribeOn(Schedulers.io())
                                .observeOn(AndroidSchedulers.mainThread())
                                .subscribe(
                                        res -> {
                                            Toast.makeText(getContext(), "Đã thêm tiền thưởng thành công", Toast.LENGTH_SHORT).show();
                                            loadPayrollDetail();
                                        },
                                        err -> Toast.makeText(getContext(), "Thêm thưởng thất bại: " + err.getMessage(), Toast.LENGTH_SHORT).show()
                                )
                );
            } else {
                CreateDeductionRequest req = new CreateDeductionRequest(staffId, amount, "PENALTY", reason);
                disposables.add(
                        managerRepository.createDeduction(req)
                                .subscribeOn(Schedulers.io())
                                .observeOn(AndroidSchedulers.mainThread())
                                .subscribe(
                                        res -> {
                                            Toast.makeText(getContext(), "Đã thêm khoản khấu trừ thành công", Toast.LENGTH_SHORT).show();
                                            loadPayrollDetail();
                                        },
                                        err -> Toast.makeText(getContext(), "Thêm khấu trừ thất bại: " + err.getMessage(), Toast.LENGTH_SHORT).show()
                                )
                );
            }
        });

        dialog.show();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        disposables.clear();
        binding = null;
    }

    private double calculateWorkedHours(StaffPayrollSummaryResponse.ShiftItem shift) {
        LocalTime checkIn = parseTime(shift.getCheckInTime());
        LocalTime checkOut = parseTime(shift.getCheckOutTime());

        if (checkIn == null || checkOut == null) return 0.0;

        Duration duration = Duration.between(checkIn, checkOut);

        // Xử lý trường hợp ca làm việc xuyên đêm
        if (duration.isNegative()) {
            duration = duration.plusDays(1);
        }

        return duration.getSeconds() / 3600.0;
    }

    private LocalTime parseTime(Object timeObj) {
        if (timeObj == null) return null;
        String timeStr = timeObj.toString().trim();
        if (timeStr.isEmpty()) return null;
        try {
            if (timeStr.matches("^\\d+(\\.\\d+)?$")) {
                double seconds = Double.parseDouble(timeStr);
                return java.time.Instant.ofEpochMilli((long) (seconds * 1000))
                        .atZone(java.time.ZoneId.systemDefault())
                        .toLocalTime();
            }
            if (timeStr.contains("T")) {
                return java.time.LocalDateTime.parse(timeStr).toLocalTime();
            }
            if (timeStr.length() >= 8) {
                return LocalTime.parse(timeStr.substring(0, 8));
            }
            if (timeStr.length() >= 5) {
                return LocalTime.parse(timeStr.substring(0, 5));
            }
            return LocalTime.parse(timeStr);
        } catch (Exception e) {
            return null;
        }
    }

    // ==================== Adapter & Models for Adjustments ====================

    private static class AdjustmentItem {
        final String title;
        final double amount;
        final boolean isBonus;

        AdjustmentItem(String title, double amount, boolean isBonus) {
            this.title = title;
            this.amount = amount;
            this.isBonus = isBonus;
        }
    }

    private class AdjustmentAdapter extends RecyclerView.Adapter<AdjustmentAdapter.ViewHolder> {
        private final List<AdjustmentItem> list = new ArrayList<>();

        void setItems(List<AdjustmentItem> items) {
            list.clear();
            if (items != null) list.addAll(items);
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            ItemSalaryAdjustmentBinding b = ItemSalaryAdjustmentBinding.inflate(
                    LayoutInflater.from(parent.getContext()), parent, false
            );
            return new ViewHolder(b);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            AdjustmentItem item = list.get(position);
            holder.binding.tvAdjustmentTitle.setText(item.title);

            DecimalFormat df = new DecimalFormat("#,###");
            if (item.isBonus) {
                holder.binding.tvAdjustmentAmount.setText("+" + df.format((long) item.amount) + "đ");
                holder.binding.tvAdjustmentAmount.setTextColor(
                        ColorUtil.getThemeColor(holder.itemView.getContext(), R.attr.colorAttendancePresent)
                );
            } else {
                holder.binding.tvAdjustmentAmount.setText("-" + df.format((long) item.amount) + "đ");
                holder.binding.tvAdjustmentAmount.setTextColor(
                        ColorUtil.getThemeColor(holder.itemView.getContext(), R.attr.colorAttendanceAbsent)
                );
            }
        }

        @Override
        public int getItemCount() {
            return list.size();
        }

        class ViewHolder extends RecyclerView.ViewHolder {
            final ItemSalaryAdjustmentBinding binding;
            ViewHolder(ItemSalaryAdjustmentBinding binding) {
                super(binding.getRoot());
                this.binding = binding;
            }
        }
    }
}
