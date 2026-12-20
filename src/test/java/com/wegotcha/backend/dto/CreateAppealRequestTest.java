package com.wegotcha.backend.dto;

import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CreateAppealRequestTest {
    private final jakarta.validation.Validator v = Validation.buildDefaultValidatorFactory().getValidator();

    private int violations(String reason) {
        var r = new CreateAppealRequest();
        r.setReason(reason);
        return v.validate(r).size();
    }

    @Test
    void blankReasonIsRejected() {
        assertEquals(1, violations(""));
        assertEquals(1, violations("   "));
        assertEquals(1, violations(null));
    }

    @Test
    void realReasonWithinLimitIsAccepted() {
        assertEquals(0, violations("I was there on time."));
        assertEquals(1, violations("x".repeat(501)));
    }
}
