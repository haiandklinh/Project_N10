package com.example.attendanceapp.ui.manager.statistic;

import android.graphics.Color;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.example.attendanceapp.databinding.FragmentManagerStatisticBinding;
import com.example.attendanceapp.domain.repository.ManagerRepository;
import com.github.mikephil.charting.components.XAxis;
import com.github.mikephil.charting.data.BarData;
import com.github.mikephil.charting.data.BarDataSet;
import com.github.mikephil.charting.data.BarEntry;
import com.github.mikephil.charting.data.PieData;
import com.github.mikephil.charting.data.PieDataSet;
import com.github.mikephil.charting.data.PieEntry;
import com.github.mikephil.charting.formatter.IndexAxisValueFormatter;
import com.github.mikephil.charting.utils.ColorTemplate;

import java.util.ArrayList;
import java.util.List;

import javax.inject.Inject;

import dagger.hilt.android.AndroidEntryPoint;
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers;
import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.disposables.CompositeDisposable;
import io.reactivex.rxjava3.schedulers.Schedulers;

@AndroidEntryPoint
public class ManagerStatisticFragment extends Fragment {

    @Inject
    ManagerRepository managerRepository;

    private FragmentManagerStatisticBinding binding;
    private final CompositeDisposable disposables = new CompositeDisposable();

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        binding = FragmentManagerStatisticBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        setupToolbar();
        loadReportData();
    }

    private void setupToolbar() {
        binding.toolbarApp.setOnBackClickListener(() -> {
            requireActivity().getOnBackPressedDispatcher().onBackPressed();
        });
        binding.toolbarApp.setTitle("Thống kê báo cáo");
    }

    private void loadReportData() {
        disposables.add(
                Single.zip(
                        managerRepository.getArriveLateReport(),
                        managerRepository.getLeaveEarlyReport(),
                        managerRepository.getAbsentReport(),
                        managerRepository.getIncompleteShiftsReport(),
                        (late, early, absent, incomplete) -> {
                            int lateCount = (late != null && late.getData() != null) ? late.getData().size() : 0;
                            int earlyCount = (early != null && early.getData() != null) ? early.getData().size() : 0;
                            int absentCount = (absent != null && absent.getData() != null) ? absent.getData().size() : 0;
                            int incompleteCount = (incomplete != null && incomplete.getData() != null) ? incomplete.getData().size() : 0;
                            return new int[]{lateCount, earlyCount, absentCount, incompleteCount};
                        }
                )
                .subscribeOn(Schedulers.io())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(
                        counts -> {
                            if (binding == null) return;
                            int late = counts[0];
                            int early = counts[1];
                            int absent = counts[2];
                            int incomplete = counts[3];

                            int totalIssues = late + early + absent + incomplete;
                            binding.tvTotalIssues.setText(String.valueOf(totalIssues));

                            double rate = totalIssues == 0 ? 100.0 : Math.max(0.0, 100.0 - (totalIssues * 1.5));
                            binding.tvCompletionRate.setText(String.format("%.1f%%", rate));

                            setupPieChart(late, early, absent, incomplete);
                            setupBarChart(late, early, absent, incomplete);
                        },
                        throwable -> {
                            setupPieChart(0, 0, 0, 0);
                            setupBarChart(0, 0, 0, 0);
                        }
                )
        );
    }

    private void setupPieChart(int late, int early, int absent, int incomplete) {
        if (binding == null) return;

        List<PieEntry> entries = new ArrayList<>();
        if (late > 0) entries.add(new PieEntry(late, "Đi muộn"));
        if (early > 0) entries.add(new PieEntry(early, "Về sớm"));
        if (absent > 0) entries.add(new PieEntry(absent, "Vắng mặt"));
        if (incomplete > 0) entries.add(new PieEntry(incomplete, "Chưa xong"));

        if (entries.isEmpty()) {
            entries.add(new PieEntry(1f, "Không có sự cố"));
        }

        PieDataSet dataSet = new PieDataSet(entries, "Sự cố");
        dataSet.setColors(ColorTemplate.MATERIAL_COLORS);
        dataSet.setValueTextColor(Color.WHITE);
        dataSet.setValueTextSize(14f);

        PieData data = new PieData(dataSet);
        binding.pieChartAttendance.setData(data);
        binding.pieChartAttendance.getDescription().setEnabled(false);
        binding.pieChartAttendance.setCenterText("Chuyên cần");
        binding.pieChartAttendance.setCenterTextSize(14f);
        binding.pieChartAttendance.animateY(1200);
        binding.pieChartAttendance.invalidate();
    }

    private void setupBarChart(int late, int early, int absent, int incomplete) {
        if (binding == null) return;

        List<BarEntry> entries = new ArrayList<>();
        entries.add(new BarEntry(0f, late));
        entries.add(new BarEntry(1f, early));
        entries.add(new BarEntry(2f, absent));
        entries.add(new BarEntry(3f, incomplete));

        BarDataSet dataSet = new BarDataSet(entries, "Số lượng sự cố");
        dataSet.setColors(ColorTemplate.MATERIAL_COLORS);
        dataSet.setValueTextColor(Color.BLACK);
        dataSet.setValueTextSize(12f);

        BarData barData = new BarData(dataSet);
        binding.barChartAttendance.setData(barData);

        String[] categories = {"Đi muộn", "Về sớm", "Vắng mặt", "Chưa xong"};
        XAxis xAxis = binding.barChartAttendance.getXAxis();
        xAxis.setValueFormatter(new IndexAxisValueFormatter(categories));
        xAxis.setPosition(XAxis.XAxisPosition.BOTTOM);
        xAxis.setDrawGridLines(false);
        xAxis.setGranularity(1f);

        binding.barChartAttendance.getDescription().setEnabled(false);
        binding.barChartAttendance.animateY(1000);
        binding.barChartAttendance.invalidate();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        disposables.clear();
        binding = null;
    }
}
