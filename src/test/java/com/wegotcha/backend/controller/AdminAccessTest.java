package com.wegotcha.backend.controller;

import com.wegotcha.backend.service.AdminNumbersService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.type.filter.RegexPatternTypeFilter;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.web.bind.annotation.RequestMapping;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = AdminAccessTest.Config.class)
class AdminAccessTest {
    @Configuration
    @EnableMethodSecurity
    @Import(AdminNumbersController.class)
    static class Config {}

    @Autowired AdminNumbersController numbers;
    @MockBean AdminNumbersService service;

    @Test
    @WithMockUser(roles = "USER")
    void aNormalUserIsRefused() {
        assertThrows(AccessDeniedException.class, () -> numbers.numbers(null, null));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void anAdminIsAllowed() {
        assertDoesNotThrow(() -> numbers.numbers(null, null));
    }

    /** Catches a new admin address added without the admin check. */
    @Test
    void everyAdminAddressIsAdminOnly() throws Exception {
        var scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new RegexPatternTypeFilter(Pattern.compile(".*Controller")));
        List<String> open = new ArrayList<>();
        int checked = 0;
        for (var bean : scanner.findCandidateComponents("com.wegotcha.backend.controller")) {
            for (Method m : Class.forName(bean.getBeanClassName()).getDeclaredMethods()) {
                var route = AnnotatedElementUtils.findMergedAnnotation(m, RequestMapping.class);
                if (route == null) continue;
                var base = m.getDeclaringClass().getAnnotation(RequestMapping.class);
                String path = (base == null ? "" : String.join("", base.path().length > 0 ? base.path() : base.value()))
                    + String.join("", route.path());
                if (!path.contains("/admin")) continue;
                checked++;
                PreAuthorize rule = m.getAnnotation(PreAuthorize.class);
                if (rule == null) rule = m.getDeclaringClass().getAnnotation(PreAuthorize.class);
                if (rule == null || !rule.value().equals("hasRole('ADMIN')")) open.add(m.toString());
            }
        }
        assertTrue(checked > 20, "found only " + checked);
        assertEquals(List.of(), open);
    }
}
