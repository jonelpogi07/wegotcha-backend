package com.wegotcha.backend.support;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.repository.*;
import com.wegotcha.backend.service.*;

import static org.mockito.Mockito.mock;

/** The real staff rules with nobody hired, so only owners pass. */
public final class TestStaff {
    private TestStaff() {}

    public static BusinessStaffService none() {
        return with(mock(BusinessStaffRepository.class), mock(ServiceProviderRepository.class), mock(NotificationService.class));
    }

    public static BusinessStaffService with(BusinessStaffRepository rows, ServiceProviderRepository providers, NotificationService notifications) {
        return new BusinessStaffService(rows, mock(StaffActionRepository.class), mock(MerchantRepository.class), providers,
            mock(PropertyRepository.class), mock(UserRepository.class), mock(CurrentUser.class), notifications);
    }
}
