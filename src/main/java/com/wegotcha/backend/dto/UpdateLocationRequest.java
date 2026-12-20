package com.wegotcha.backend.dto;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class UpdateLocationRequest {
    private Double lat;
    private Double lng;
}
