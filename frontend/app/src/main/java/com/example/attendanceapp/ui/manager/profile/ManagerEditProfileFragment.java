package com.example.attendanceapp.ui.manager.profile;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.navigation.Navigation;

import com.example.attendanceapp.R;
import com.example.attendanceapp.databinding.FragmentEditManagerProfileBinding;
import com.example.attendanceapp.databinding.ItemProfileMenuRowBinding;

public class ManagerEditProfileFragment extends Fragment {

    private FragmentEditManagerProfileBinding binding;

    public ManagerEditProfileFragment() {
        // Required empty public constructor
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentEditManagerProfileBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        setupToolbar();
        setupMenuRows();
        setupListeners();
    }

    private void setupToolbar() {
        binding.layoutToolbar.setTitle("Chỉnh sửa hồ sơ Quản lý");
        binding.layoutToolbar.setOnBackClickListener(() ->
            Navigation.findNavController(requireView()).navigateUp()
        );
    }

    private void setupMenuRows() {
        bindRow(binding.rowBasicInfo, R.drawable.ic_profile, "Thông tin cá nhân cơ bản");
    }

    private void bindRow(ItemProfileMenuRowBinding row, int iconRes, String label) {
        row.ivRowIcon.setImageResource(iconRes);
        row.tvRowLabel.setText(label);
    }

    private void setupListeners() {
        binding.rowBasicInfo.getRoot().setOnClickListener(v -> 
            Navigation.findNavController(v).navigate(R.id.action_managerEditProfileFragment_to_managerEditBasicInfoFragment)
        );
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
