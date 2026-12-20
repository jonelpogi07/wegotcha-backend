package com.wegotcha.backend.common;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;

import java.util.NoSuchElementException;

import org.springframework.http.HttpMethod;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GlobalExceptionHandlerTest {
    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void statusWithoutReasonStillReturnsItsStatus() {
        var res = handler.handle(new ResponseStatusException(HttpStatus.NOT_FOUND), new MockHttpServletRequest());
        assertEquals(404, res.getStatusCode().value());
        assertEquals("Not Found", res.getBody().get("message"));
    }

    @Test
    void wrongHttpMethodIsMethodNotAllowed() {
        var res = handler.wrongMethod(new org.springframework.web.HttpRequestMethodNotSupportedException("GET"), new MockHttpServletRequest());
        assertEquals(405, res.getStatusCode().value());
    }

    @Test
    void oversizeUploadIsPayloadTooLarge() {
        var res = handler.tooLarge(new org.springframework.web.multipart.MaxUploadSizeExceededException(8L * 1024 * 1024), new MockHttpServletRequest());
        assertEquals(413, res.getStatusCode().value());
    }

    @Test
    void missingEntityIsNotFound() {
        var res = handler.notFound(new NoSuchElementException(), new MockHttpServletRequest());
        assertEquals(404, res.getStatusCode().value());
    }

    @Test
    void unreadableBodyIsBadRequest() {
        var res = handler.badRequest(new HttpMessageNotReadableException("x", new MockHttpInputMessage(new byte[0])), new MockHttpServletRequest());
        assertEquals(400, res.getStatusCode().value());
        assertEquals("Request body is invalid", res.getBody().get("message"));
    }

    @Test
    void typeMismatchIsBadRequest() {
        var ex = new MethodArgumentTypeMismatchException("abc", Long.class, "id", null, new NumberFormatException());
        var res = handler.badRequest(ex, new MockHttpServletRequest());
        assertEquals(400, res.getStatusCode().value());
        assertEquals("Invalid value for id", res.getBody().get("message"));
    }

    @Test
    void unknownRouteIsNotFound() {
        var res = handler.noRoute(new NoResourceFoundException(HttpMethod.GET, "api/v1/nope"), new MockHttpServletRequest());
        assertEquals(404, res.getStatusCode().value());
    }

    @Test
    void notNullViolationIsNotCalledDuplicate() {
        var ex = new org.springframework.dao.DataIntegrityViolationException(
            "... null value in column \"category\" of relation \"merchants\" violates not-null constraint ...");
        var res = handler.handleConflict(ex, new MockHttpServletRequest());
        assertEquals(400, res.getStatusCode().value());
        assertEquals("A required value is missing", res.getBody().get("message"));
    }

    @Test
    void notNullSqlStateOnRootCauseIsBadRequest() {
        var cause = new java.sql.SQLException("irrelevant wording", "23502");
        var res = handler.handleConflict(new org.springframework.dao.DataIntegrityViolationException("x", cause), new MockHttpServletRequest());
        assertEquals(400, res.getStatusCode().value());
        assertEquals("A required value is missing", res.getBody().get("message"));
    }

    @Test
    void uniqueViolationWithoutPhoneIsDuplicate() {
        var cause = new java.sql.SQLException("duplicate key value violates unique constraint \"uk_email\"", "23505");
        var res = handler.handleConflict(new org.springframework.dao.DataIntegrityViolationException("x", cause), new MockHttpServletRequest());
        assertEquals(409, res.getStatusCode().value());
        assertEquals("Duplicate value", res.getBody().get("message"));
    }

    @Test
    void phoneViolationStaysConflict() {
        var res = handler.handleConflict(new org.springframework.dao.DataIntegrityViolationException("unique phone_key"), new MockHttpServletRequest());
        assertEquals(409, res.getStatusCode().value());
        assertEquals("Phone number is already registered", res.getBody().get("message"));
    }
}
