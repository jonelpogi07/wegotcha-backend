package com.wegotcha.backend.dto;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wegotcha.backend.domain.MerchantCategory;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CreateMerchantRequestTest {
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void acceptsMultipleCategories() throws Exception {
        CreateMerchantRequest request = objectMapper.readValue(
                "{\"name\":\"Shop\",\"categories\":[\"FOOD\",\"BAKERY\"]}",
                CreateMerchantRequest.class);

        assertEquals(List.of(MerchantCategory.FOOD, MerchantCategory.BAKERY), request.getCategories());
    }

    @Test
    void acceptsLocationPin() throws Exception {
        CreateMerchantRequest request = objectMapper.readValue(
                "{\"name\":\"Shop\",\"lat\":15.5,\"lng\":120.6}", CreateMerchantRequest.class);

        assertEquals(15.5, request.getLat());
        assertEquals(120.6, request.getLng());
    }
}
