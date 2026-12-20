package com.wegotcha.backend.dto;

import java.util.List;

/** Road polylines as [lat,lng] pairs. Legs are null when there is nothing to draw. */
public record OrderRouteDTO(List<double[]> toStore, List<double[]> toDropoff, boolean estimated, Integer etaMinutes) {
    public static OrderRouteDTO none() { return new OrderRouteDTO(null, null, false, null); }
}
