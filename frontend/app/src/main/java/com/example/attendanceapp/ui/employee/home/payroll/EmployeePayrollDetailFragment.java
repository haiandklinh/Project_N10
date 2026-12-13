package com.example.attendanceapp.ui.employee.home.payroll;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.example.attendanceapp.R;
import com.example.attendanceapp.core.utils.ColorUtil;
import com.example.attendanceapp.core.utils.PayrollCalculator;
import com.example.attendanceapp.data.dto.response.staff.StaffPayrollResponse;
import com.example.attendanceapp.databinding.FragmentPayrollDetailBinding;
import com.example.attendanceapp.domain.repository.SessionRepository;

import java.text.DecimalFormat;

import javax.inject.Inject;

import dagger.hilt.android.AndroidEntryPoint;
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers;
import io.reactivex.rxjava3.disposables.CompositeDisposable;
import io.reactivex.rxjava3.schedulers.Schedulers;

@AndroidEntryPoint
public class EmployeePayrollDetailFragment extends Fragment {

    private FragmentPayrollDetailBinding binding;
    private final CompositeDisposable disposables = new CompositeDisposable();
    private boolean isPaid = false;
    private String month = "09/2026";
    private StaffPayrollResponse payrollData;

    @Inject
    SessionRepository sessionRepository;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        binding = FragmentPayrollDetailBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        if (getArguments() != null) {
            isPaid = getArguments().getBoolean("isPaid", false);
            month = getArguments().getString("month", "09/2026");
            payrollData = (StaffPayrollResponse) getArguments().getSerializable("payroll_data");
        }

        setupListeners();
        loadEmployeeProfile();
        bindData();
    }

    private void setupListeners() {
        binding.toolbarApp.setOnBackClickListener(() -> {
            requireActivity().getOnBackPressedDispatcher().onBackPressed();
        });
        binding.btnSharePayroll.setOnClickListener(v -> sharePayroll());
    }

    private void sharePayroll() {
        if (payrollData == null) {
            android.widget.Toast.makeText(getContext(), "Không có dữ liệu phiếu lương để chia sẻ", android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        DecimalFormat df = new DecimalFormat("#,###");
        double shiftRate = payrollData.getBaseSalary();
        int shifts = payrollData.getNumberOfWorkShifts();
        double baseShiftPay = PayrollCalculator.calculateBaseShiftPay(shiftRate, shifts);
        String shareContent = "📋 THÔNG TIN PHIẾU LƯƠNG\n"
                + "• Nhân viên: " + binding.tvEmployeeName.getText().toString() + "\n"
                + "• Kỳ lương: " + month + "\n"
                + "• Đơn vị: " + binding.tvDepartment.getText().toString() + "\n"
                + "-----------------------------\n"
                + "• Đơn giá 1 ca: " + df.format((long) shiftRate) + " đ/ca\n"
                + "• Số ca làm thực tế: " + shifts + " ca\n"
                + "• Lương theo ca: " + df.format((long) baseShiftPay) + " đ\n"
                + "• Thưởng & phụ cấp: " + binding.rowBonus.tvRowValue.getText().toString() + "\n"
                + "• Khấu trừ & phạt: " + binding.rowDeductions.tvRowValue.getText().toString() + "\n"
                + "-----------------------------\n"
                + "💵 TỔNG THỰC LĨNH: " + df.format((long) payrollData.getTotalSalary()) + " đ\n"
                + "• Trạng thái: " + (isPaid ? "Đã thanh toán" : "Đang xử lý");

        android.content.Intent sendIntent = new android.content.Intent();
        sendIntent.setAction(android.content.Intent.ACTION_SEND);
        sendIntent.putExtra(android.content.Intent.EXTRA_TEXT, shareContent);
        sendIntent.setType("text/plain");
        startActivity(android.content.Intent.createChooser(sendIntent, "Chia sẻ phiếu lương qua"));
    }

    private void loadEmployeeProfile() {
        if (sessionRepository == null) return;
        disposables.add(
                sessionRepository.getCurrentUser()
                        .subscribeOn(Schedulers.io())
                        .observeOn(AndroidSchedulers.mainThread())
                        .subscribe(
                                user -> {
                                    if (binding == null) return;
                                    if (user != null) {
                                        if (user.getFullName() != null && !user.getFullName().isEmpty()) {
                                            binding.tvEmployeeName.setText(user.getFullName());
                                        }
                                        if (user.getCompanyName() != null && !user.getCompanyName().isEmpty()) {
                                            binding.tvDepartment.setText(user.getCompanyName());
                                        }
                                    }
                                },
                                error -> {}
                        )
        );
    }

    private void bindData() {
        binding.toolbarApp.setTitle("Phiếu lương – " + month.replace("Tháng ", ""));
        binding.tvLabelNetSalary.setText("Thực lĩnh " + month);

        DecimalFormat df = new DecimalFormat("#,###");

        if (payrollData != null) {
            double shiftRate = payrollData.getBaseSalary();
            double total = payrollData.getTotalSalary();
            int shifts = payrollData.getNumberOfWorkShifts();
            double baseShiftPay = PayrollCalculator.calculateBaseShiftPay(shiftRate, shifts);
            double totalBonus = payrollData.getTotalBonus();
            double totalDeduction = payrollData.getTotalDeduction();

            if (payrollData.getCompanyName() != null && !payrollData.getCompanyName().isEmpty()) {
                binding.tvDepartment.setText(payrollData.getCompanyName());
            }

            // Lương theo ca (đơn giá 1 ca * số ca)
            binding.rowBaseSalary.ivRowIcon.setImageResource(R.drawable.ic_money);
            binding.rowBaseSalary.tvRowLabel.setText("Lương theo ca (" + df.format((long) shiftRate) + " đ/ca)");
            binding.rowBaseSalary.tvRowValue.setText(df.format((long) baseShiftPay) + " đ");

            // Ngày / Ca công thực tế
            binding.rowActualWork.ivRowIcon.setImageResource(R.drawable.ic_calendar);
            binding.rowActualWork.tvRowLabel.setText("Ca làm việc thực tế");
            binding.rowActualWork.tvRowValue.setText(shifts + " ca");

            // Thưởng & phụ cấp (số thực từ backend)
            binding.rowBonus.ivRowIcon.setImageResource(R.drawable.ic_gift);
            binding.rowBonus.tvRowLabel.setText("Thưởng & phụ cấp");
            binding.rowBonus.tvRowValue.setText(totalBonus > 0 ? "+" + df.format((long) totalBonus) + " đ" : "0 đ");
            binding.rowBonus.tvRowValue.setTextColor(
                    ColorUtil.getThemeColor(binding.rowBonus.tvRowValue, R.attr.colorAttendancePresent)
            );

            // Khấu trừ & phạt (số thực từ backend)
            binding.rowDeductions.ivRowIcon.setImageResource(R.drawable.ic_heart_broken);
            binding.rowDeductions.tvRowLabel.setText("Khấu trừ & phạt");
            binding.rowDeductions.tvRowValue.setText(totalDeduction > 0 ? "-" + df.format((long) totalDeduction) + " đ" : "0 đ");
            binding.rowDeductions.tvRowValue.setTextColor(
                    ColorUtil.getThemeColor(binding.rowDeductions.tvRowValue, R.attr.colorAttendanceAbsent)
            );

            // Tổng thực lĩnh
            binding.rowTotalNet.ivRowIcon.setImageResource(R.drawable.ic_money);
            binding.rowTotalNet.tvRowLabel.setText("Tổng thực lĩnh");
            binding.rowTotalNet.tvRowLabel.setTypeface(null, android.graphics.Typeface.BOLD);
            binding.rowTotalNet.tvRowValue.setText(df.format((long) total) + " đ");
            binding.rowTotalNet.tvRowValue.setTextColor(
                    ColorUtil.getThemeColor(binding.rowTotalNet.tvRowValue, R.attr.colorPrimary)
            );

            binding.tvNetSalaryAmount.setText(df.format((long) total) + " đ");

            // 3 Card tóm tắt phía dưới
            binding.tvSummaryDays.setText(String.valueOf(shifts));
            binding.tvSummaryBonus.setText(totalBonus > 0 ? "+" + formatShortAmount(totalBonus) : "0");
            binding.tvSummaryDeduction.setText(totalDeduction > 0 ? "-" + formatShortAmount(totalDeduction) : "0");

            if (isPaid) {
                binding.tvPaymentDate.setVisibility(View.VISIBLE);
                binding.ivStatus.setVisibility(View.VISIBLE);
                String payDate = payrollData.getTimeCreate() != null && payrollData.getTimeCreate().length() >= 10
                        ? payrollData.getTimeCreate().substring(0, 10)
                        : "Kỳ thanh toán";
                binding.tvPaymentDate.setText("Đã xác nhận ngày " + payDate);
            } else {
                binding.tvPaymentDate.setVisibility(View.VISIBLE);
                binding.ivStatus.setVisibility(View.GONE);
                binding.tvPaymentDate.setText("Trạng thái: Đang tổng hợp công nợ");
            }
        } else {
            // Fallback khi không có object truyền sang
            binding.rowBaseSalary.ivRowIcon.setImageResource(R.drawable.ic_money);
            binding.rowBaseSalary.tvRowLabel.setText("Lương cơ bản");
            binding.rowBaseSalary.tvRowValue.setText("0 đ");

            binding.tvNetSalaryAmount.setText("0 đ");
            binding.tvPaymentDate.setVisibility(View.GONE);
            binding.ivStatus.setVisibility(View.GONE);
        }
    }

    private String formatShortAmount(double amount) {
        if (amount <= 0) return "0";
        if (amount >= 1_000_000) {
            return String.format(java.util.Locale.US, "%.1fM", amount / 1_000_000);
        } else if (amount >= 1_000) {
            return String.format(java.util.Locale.US, "%.0fK", amount / 1_000);
        }
        return String.format(java.util.Locale.US, "%.0f", amount);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        disposables.clear();
        binding = null;
    }
}
