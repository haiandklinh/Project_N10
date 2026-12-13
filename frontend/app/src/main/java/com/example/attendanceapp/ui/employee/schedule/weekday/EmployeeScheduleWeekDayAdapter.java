package com.example.attendanceapp.ui.employee.schedule.weekday;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.example.attendanceapp.R;
import com.example.attendanceapp.core.utils.ColorUtil;
import com.example.attendanceapp.databinding.ItemScheduleWeekDayBinding;
import com.example.attendanceapp.domain.model.AttendanceStatus;
import com.example.attendanceapp.domain.model.WeekDay;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

public class EmployeeScheduleWeekDayAdapter extends RecyclerView.Adapter<EmployeeScheduleWeekDayAdapter.WeekDayViewHolder> {

    private final List<WeekDay> days = new ArrayList<>();
    private LocalDate selectedDate;
    private OnDayClickListener onDayClickListener;

    public interface OnDayClickListener {
        void onDayClick(WeekDay day);
    }

    public EmployeeScheduleWeekDayAdapter(List<WeekDay> days) {
        if (days != null) {
            this.days.addAll(days);
        }
        this.selectedDate = LocalDate.now();
    }

    public void setOnDayClickListener(OnDayClickListener listener) {
        this.onDayClickListener = listener;
    }

    public void submitList(List<WeekDay> newDays) {
        days.clear();
        if (newDays != null) {
            days.addAll(newDays);
        }
        notifyDataSetChanged();
    }

    public void setSelectedDate(LocalDate date) {
        if (date != null && !date.equals(this.selectedDate)) {
            this.selectedDate = date;
            notifyDataSetChanged();
        }
    }

    @NonNull
    @Override
    public WeekDayViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemScheduleWeekDayBinding binding = ItemScheduleWeekDayBinding.inflate(
                LayoutInflater.from(parent.getContext()),
                parent,
                false
        );
        return new WeekDayViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull WeekDayViewHolder holder, int position) {
        holder.bind(days.get(position));
    }

    @Override
    public int getItemCount() {
        return days.size();
    }

    class WeekDayViewHolder extends RecyclerView.ViewHolder {

        private final ItemScheduleWeekDayBinding binding;

        public WeekDayViewHolder(ItemScheduleWeekDayBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        public void bind(WeekDay weekDay) {
            Context context = itemView.getContext();
            LocalDate date = weekDay.getDate();
            boolean isSelected = date.equals(selectedDate);
            boolean isToday = date.equals(LocalDate.now());

            // 1. Format Tên Thứ (T2, T3, T4... / CN)
            String dayOfWeekName = getShortDayOfWeekName(date);
            binding.tvDayOfWeek.setText(dayOfWeekName);

            // 2. Format Số Ngày (1, 2, 15...)
            binding.tvDayNumber.setText(String.valueOf(date.getDayOfMonth()));

            // 3. Xử lý Icon chỉ báo trạng thái ca làm dựa theo AttendanceStatus
            setupStatusIcon(weekDay.getStatus());

            // 4. Bỏ hoàn toàn stroke viền Card
            binding.cardDayItem.setStrokeWidth(0);

            boolean isPast = date.isBefore(LocalDate.now());

            // 5. Xử lý màu sắc Text (Ngày hôm nay luôn có màu colorPrimary)
            int textColor;
            if (isToday) {
                textColor = ColorUtil.getThemeColor(context, R.attr.colorPrimary);
            } else if (isPast && !isSelected) {
                textColor = android.graphics.Color.parseColor("#9E9E9E");
            } else {
                textColor = ColorUtil.getThemeColor(
                        context,
                        com.google.android.material.R.attr.colorOnSurfaceVariant
                );
            }
            binding.tvDayOfWeek.setTextColor(textColor);
            binding.tvDayNumber.setTextColor(textColor);

            // 6. Xử lý màu nền Card khi Chọn vs Không chọn
            if (isSelected) {
                int containerColor = ColorUtil.getThemeColor(context, R.attr.colorPrimaryContainer);
                binding.cardDayItem.setCardBackgroundColor(containerColor);
                binding.cardDayItem.setAlpha(1.0f);
            } else {
                int surfaceVariantColor = ColorUtil.getThemeColor(
                        context,
                        com.google.android.material.R.attr.colorSurfaceVariant
                );
                binding.cardDayItem.setCardBackgroundColor(surfaceVariantColor);
                binding.cardDayItem.setAlpha(isPast ? 0.55f : 1.0f);
            }

            // 7. Sự kiện Click ô ngày
            itemView.setOnClickListener(v -> {
                setSelectedDate(date);
                if (onDayClickListener != null) {
                    onDayClickListener.onDayClick(weekDay);
                }
            });
        }

        private String getShortDayOfWeekName(LocalDate date) {
            switch (date.getDayOfWeek()) {
                case MONDAY: return "T2";
                case TUESDAY: return "T3";
                case WEDNESDAY: return "T4";
                case THURSDAY: return "T5";
                case FRIDAY: return "T6";
                case SATURDAY: return "T7";
                case SUNDAY: return "CN";
                default: return "";
            }
        }

        private void setupStatusIcon(AttendanceStatus status) {
            Context context = itemView.getContext();
            int iconRes = status.getIconRes();
            int color = ColorUtil.getThemeColor(context, status.getColorAttr());

            binding.ivDayStatus.setVisibility(View.VISIBLE);
            binding.ivDayStatus.setImageResource(iconRes);
            binding.ivDayStatus.setImageTintList(ColorStateList.valueOf(color));
        }
    }
}