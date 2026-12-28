package com.wegotcha.backend.common;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class EasyPasswordsTest {
    @Test
    void theSharedExamplesAreJudgedRight() throws IOException {
        Map<String, List<List<String>>> examples;
        try (InputStream in = getClass().getResourceAsStream("/password-examples.json")) {
            examples = new ObjectMapper().readValue(new InputStreamReader(in, StandardCharsets.UTF_8), new TypeReference<>() {});
        }
        for (String kind : new String[]{"easy", "fine"}) {
            assertFalse(examples.get(kind).isEmpty());
            for (List<String> row : examples.get(kind)) {
                String[] personal = row.subList(1, row.size()).toArray(String[]::new);
                assertEquals(kind.equals("easy"), EasyPasswords.tooEasy(row.get(0), personal), row.get(0));
            }
        }
    }

    @Test
    void anEasyPasswordIsRefusedWithAMessage() {
        ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> EasyPasswords.require("12345678"));
        assertEquals(400, e.getStatusCode().value());
        assertEquals("This password is too easy to guess. Try a few words together.", e.getReason());
    }
}
