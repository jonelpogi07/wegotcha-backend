package com.wegotcha.backend.dto;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class UpdatePropertyRequest extends CreatePropertyRequest {
    private Boolean isActive;
}
