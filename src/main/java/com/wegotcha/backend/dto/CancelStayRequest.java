package com.wegotcha.backend.dto;

import lombok.Getter;
import lombok.Setter;

/** Required for an owner cancellation; checked in StayLifecycleService so both callers agree. */
@Getter
@Setter
public class CancelStayRequest {
    private String reason;
}
