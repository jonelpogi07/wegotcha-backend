package com.wegotcha.backend.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter @Setter
public class RiderModerationRequest {
    public enum Action { APPROVE, REJECT, SUSPEND, REINSTATE }
    @NotNull private Action action;
    /** Required for REJECT and SUSPEND. */
    @Size(max = 500) private String note;
}
