package com.example.attendanceapp.ui.employee.profile;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.Navigation;

import com.example.attendanceapp.databinding.FragmentJobInfoBinding;

import dagger.hilt.android.AndroidEntryPoint;

@AndroidEntryPoint
public class EmployeeJobInfoFragment extends Fragment {

    private FragmentJobInfoBinding binding;
    private EmployeeJobInfoViewModel viewModel;

    public EmployeeJobInfoFragment() {
        // Required empty public constructor
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        viewModel = new ViewModelProvider(this).get(EmployeeJobInfoViewModel.class);
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentJobInfoBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        setupToolbar();
        setupObservers();
    }

    private void setupToolbar() {
        binding.layoutToolbar.setTitle("Thông tin công việc");
        binding.layoutToolbar.setOnBackClickListener(() ->
                Navigation.findNavController(requireView()).navigateUp()
        );
    }

    private void setupObservers() {
        viewModel.getStaffCompany().observe(getViewLifecycleOwner(), company -> {
            if (company != null) {
                binding.etCompanyName.setText(company.getCompanyName() != null ? company.getCompanyName() : "Chưa cập nhật");
                binding.etManager.setText(company.getManagerName() != null ? company.getManagerName() : "Chưa cập nhật");
                binding.etPosition.setText(company.getPositionStaff() != null ? company.getPositionStaff() : "Nhân viên");
            }
        });

        viewModel.getUserAccount().observe(getViewLifecycleOwner(), user -> {
            if (user != null) {
                CharSequence text = binding.etCompanyName.getText();
                if ((text == null || text.toString().isEmpty()) && user.getCompanyName() != null) {
                    binding.etCompanyName.setText(user.getCompanyName());
                }
            }
        });

        viewModel.getError().observe(getViewLifecycleOwner(), error -> {
            if (error != null && !error.isEmpty()) {
                Toast.makeText(requireContext(), error, Toast.LENGTH_SHORT).show();
            }
        });

        binding.etWorkShift.setText("Ca làm việc tiêu chuẩn");
        binding.etShiftTime.setText("08:00 - 17:30");
        binding.etCheckInRadius.setText("100 mét (GPS)");
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
