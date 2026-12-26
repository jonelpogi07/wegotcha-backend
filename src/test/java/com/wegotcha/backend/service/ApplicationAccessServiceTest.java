package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.Application;
import com.wegotcha.backend.domain.ApplicationStatus;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ApplicationAccessServiceTest {

    @Test
    void chatOpenWhileOffered() {
        ApplicationAccessService access = new ApplicationAccessService(null, null, null, com.wegotcha.backend.support.TestStaff.none());
        EnumSet<ApplicationStatus> open = EnumSet.of(ApplicationStatus.SCREENING, ApplicationStatus.OFFERED, ApplicationStatus.ACCEPTED);
        for (ApplicationStatus s : ApplicationStatus.values()) {
            assertEquals(open.contains(s), access.canChat(Application.builder().status(s).build()), s.name());
        }
    }
}
