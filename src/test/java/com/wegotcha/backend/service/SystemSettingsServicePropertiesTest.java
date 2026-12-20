package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.SystemSettings;
import com.wegotcha.backend.repository.SystemSettingsRepository;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SystemSettingsServicePropertiesTest {
    @Test
    void isPropertiesEnabledReflectsFlag() {
        SystemSettingsRepository repo = mock(SystemSettingsRepository.class);
        SystemSettings s = SystemSettings.builder().propertiesEnabled(false).build();
        when(repo.findFirstByOrderByIdAsc()).thenReturn(Optional.of(s));
        assertFalse(new SystemSettingsService(repo).isPropertiesEnabled());
    }

    @Test
    void propertiesEnabledDefaultsTrue() {
        assertTrue(SystemSettings.builder().build().getPropertiesEnabled());
    }
}
