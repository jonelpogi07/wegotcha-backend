package com.wegotcha.backend.support;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class OnlyLocalDatabaseTest {
    @Test
    void onlyThisComputer() {
        assertDoesNotThrow(() -> OnlyLocalDatabase.check("jdbc:postgresql://127.0.0.1:55432/postgres"));
        assertDoesNotThrow(() -> OnlyLocalDatabase.check(""));
        assertThrows(IllegalStateException.class, () -> OnlyLocalDatabase.check("jdbc:postgresql://ep-x.neon.tech/neondb"));
        assertThrows(IllegalStateException.class, () -> OnlyLocalDatabase.check("jdbc:postgresql://127.0.0.1.evil.test/x"));
    }
}
