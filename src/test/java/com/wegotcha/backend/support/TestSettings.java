package com.wegotcha.backend.support;

import com.wegotcha.backend.domain.SystemSettings;
import com.wegotcha.backend.service.SystemSettingsService;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The settings a new install starts with. */
public final class TestSettings {
    private TestSettings() {}

    public static SystemSettingsService defaults() {
        SystemSettingsService settings = mock(SystemSettingsService.class);
        when(settings.getOrCreate()).thenReturn(SystemSettings.builder().build());
        return settings;
    }
}
