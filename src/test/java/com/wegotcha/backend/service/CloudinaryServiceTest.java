package com.wegotcha.backend.service;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;

class CloudinaryServiceTest {
    private final CloudinaryService service = new CloudinaryService(null);

    @Test
    void textLabelledAsPngIsRejectedBeforeUpload() {
        var f = new MockMultipartFile("file", "t.png", "image/png", "<script>alert(1)</script>".getBytes());
        var ex = assertThrows(ResponseStatusException.class, () -> service.upload(f, "x"));
        assertEquals(400, ex.getStatusCode().value());
    }

    @Test
    void realSignaturesAreAccepted() {
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0, 0, 0};
        byte[] jpg = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0, 0, 0, 0, 0, 0, 0, 0, 0};
        byte[] webp = {'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'E', 'B', 'P'};
        assertTrue(CloudinaryService.looksLikeImage(png));
        assertTrue(CloudinaryService.looksLikeImage(jpg));
        assertTrue(CloudinaryService.looksLikeImage(webp));
        assertFalse(CloudinaryService.looksLikeImage("hello world, not an image".getBytes()));
    }
}
