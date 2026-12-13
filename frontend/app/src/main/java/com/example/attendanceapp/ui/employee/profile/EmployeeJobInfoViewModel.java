package com.example.attendanceapp.ui.employee.profile;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import com.example.attendanceapp.data.dto.response.staff.StaffCompanyResponse;
import com.example.attendanceapp.domain.model.UserAccount;
import com.example.attendanceapp.domain.repository.StaffRepository;
import com.example.attendanceapp.domain.usecase.profile.ObserveCurrentUserUseCase;

import javax.inject.Inject;

import dagger.hilt.android.lifecycle.HiltViewModel;
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers;
import io.reactivex.rxjava3.disposables.CompositeDisposable;
import io.reactivex.rxjava3.schedulers.Schedulers;

@HiltViewModel
public class EmployeeJobInfoViewModel extends ViewModel {

    private final ObserveCurrentUserUseCase observeCurrentUserUseCase;
    private final StaffRepository staffRepository;
    private final CompositeDisposable disposables = new CompositeDisposable();

    private final MutableLiveData<Boolean> isLoading = new MutableLiveData<>(false);
    private final MutableLiveData<UserAccount> userAccount = new MutableLiveData<>();
    private final MutableLiveData<StaffCompanyResponse> staffCompany = new MutableLiveData<>();
    private final MutableLiveData<String> error = new MutableLiveData<>();

    @Inject
    public EmployeeJobInfoViewModel(
            ObserveCurrentUserUseCase observeCurrentUserUseCase,
            StaffRepository staffRepository
    ) {
        this.observeCurrentUserUseCase = observeCurrentUserUseCase;
        this.staffRepository = staffRepository;

        observeUser();
        loadCompanyInfo();
    }

    public LiveData<Boolean> getIsLoading() { return isLoading; }
    public LiveData<UserAccount> getUserAccount() { return userAccount; }
    public LiveData<StaffCompanyResponse> getStaffCompany() { return staffCompany; }
    public LiveData<String> getError() { return error; }

    private void observeUser() {
        disposables.add(observeCurrentUserUseCase.execute()
                .subscribeOn(Schedulers.io())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(
                        userAccount::setValue,
                        throwable -> {}
                ));
    }

    public void loadCompanyInfo() {
        isLoading.setValue(true);
        disposables.add(staffRepository.getMyCompanies()
                .subscribeOn(Schedulers.io())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(
                        response -> {
                            isLoading.setValue(false);
                            if (response != null && response.getData() != null && !response.getData().isEmpty()) {
                                staffCompany.setValue(response.getData().get(0));
                            }
                        },
                        throwable -> {
                            isLoading.setValue(false);
                            error.setValue(throwable.getMessage());
                        }
                ));
    }

    @Override
    protected void onCleared() {
        super.onCleared();
        disposables.clear();
    }
}
