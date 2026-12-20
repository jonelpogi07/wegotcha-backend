package com.wegotcha.backend.dto;

import lombok.Builder;
import lombok.Value;

@Value
@Builder
public class CodStatusDTO {
    int deliveredCount;
    int unlockAt;
    boolean unlocked;
    int maxTotal;
    boolean withinCap;
    /** Why COD is unavailable; null when it is allowed. */
    String message;
}
