package com.wegotcha.backend.common;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String,Object>> handle(ResponseStatusException ex, HttpServletRequest req) {
        // Map.of rejects nulls; a reason-less status used to crash here and surface as a bare 403.
        HttpStatus known = HttpStatus.resolve(ex.getStatusCode().value());
        String reason = ex.getReason() != null ? ex.getReason() : known != null ? known.getReasonPhrase() : "Error";
        return ResponseEntity.status(ex.getStatusCode()).body(Map.of(
            "timestamp", ManilaTime.now().toString(),
            "status", ex.getStatusCode().value(),
            "error", reason,
            "message", reason,
            "path", req.getRequestURI()));
    }

    // Client mistakes: answer 400/404 instead of falling through to the 500 catch-all.
    @ExceptionHandler({
        org.springframework.http.converter.HttpMessageNotReadableException.class,
        org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class,
        org.springframework.web.bind.MissingServletRequestParameterException.class,
        org.springframework.web.multipart.support.MissingServletRequestPartException.class})
    public ResponseEntity<Map<String,Object>> badRequest(Exception ex, HttpServletRequest req) {
        String reason;
        if (ex instanceof org.springframework.web.method.annotation.MethodArgumentTypeMismatchException mismatch) {
            reason = "Invalid value for " + mismatch.getName();
        } else if (ex instanceof org.springframework.web.bind.MissingServletRequestParameterException missing) {
            reason = "Missing parameter " + missing.getParameterName();
        } else {
            reason = "Request body is invalid";
        }
        return handle(new ResponseStatusException(HttpStatus.BAD_REQUEST, reason), req);
    }

    @ExceptionHandler(org.springframework.web.servlet.resource.NoResourceFoundException.class)
    public ResponseEntity<Map<String,Object>> noRoute(org.springframework.web.servlet.resource.NoResourceFoundException ex, HttpServletRequest req) {
        return handle(new ResponseStatusException(HttpStatus.NOT_FOUND), req);
    }

    @ExceptionHandler(org.springframework.web.HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<Map<String,Object>> wrongMethod(org.springframework.web.HttpRequestMethodNotSupportedException ex, HttpServletRequest req) {
        return handle(new ResponseStatusException(HttpStatus.METHOD_NOT_ALLOWED), req);
    }

    @ExceptionHandler(org.springframework.web.multipart.MaxUploadSizeExceededException.class)
    public ResponseEntity<Map<String,Object>> tooLarge(org.springframework.web.multipart.MaxUploadSizeExceededException ex, HttpServletRequest req) {
        return handle(new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "File too large (max 8 MB)"), req);
    }

    @ExceptionHandler(java.util.NoSuchElementException.class)
    public ResponseEntity<Map<String,Object>> notFound(java.util.NoSuchElementException ex, HttpServletRequest req) {
        return handle(new ResponseStatusException(HttpStatus.NOT_FOUND), req);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String,Object>> handleValidation(MethodArgumentNotValidException ex, HttpServletRequest req) {
        String message = ex.getBindingResult().getFieldErrors().stream()
            .map(err -> err.getDefaultMessage() == null ? err.getField() + " is invalid." : err.getDefaultMessage())
            .distinct()
            .collect(java.util.stream.Collectors.joining(" "));
        if (message.isBlank()) message = "Please check the submitted values and try again.";
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of(
            "timestamp", ManilaTime.now().toString(),
            "status", 400,
            "error", "Validation failed",
            "message", message,
            "path", req.getRequestURI()));
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Map<String,Object>> handleAccessDenied(AccessDeniedException ex, HttpServletRequest req) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of(
            "timestamp", ManilaTime.now().toString(),
            "status", 403,
            "error", "Forbidden",
            "message", "You do not have permission to perform this action",
            "path", req.getRequestURI()));
    }
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Map<String,Object>> handleConflict(DataIntegrityViolationException ex, HttpServletRequest req) {
        // Log the real cause: these are usually check/unique constraint names, not duplicates.
        org.slf4j.LoggerFactory.getLogger(GlobalExceptionHandler.class)
            .warn("Data integrity violation on {}", req.getRequestURI(), ex);
        Throwable root = ex.getMostSpecificCause();
        boolean notNull = root instanceof java.sql.SQLException sql && "23502".equals(sql.getSQLState());
        if (notNull || (ex.getMessage() != null && ex.getMessage().contains("not-null"))) {
            return ResponseEntity.status(400).body(Map.of(
                "timestamp", ManilaTime.now().toString(),
                "status", 400,
                "error", "Bad Request",
                "message", "A required value is missing",
                "path", req.getRequestURI()));
        }
        String msg = ex.getMessage() != null && ex.getMessage().toLowerCase().contains("phone")
            ? "Phone number is already registered"
            : "Duplicate value";
        return ResponseEntity.status(409).body(Map.of(
            "timestamp", ManilaTime.now().toString(),
            "status", 409,
            "error", "Conflict",
            "message", msg,
            "path", req.getRequestURI()));
    }
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String,Object>> handle(Exception ex, HttpServletRequest req) {
        org.slf4j.LoggerFactory.getLogger(GlobalExceptionHandler.class)
            .error("Unhandled error on {}", req.getRequestURI(), ex);
        return ResponseEntity.status(500).body(Map.of(
            "timestamp", ManilaTime.now().toString(),
            "status", 500,
            "error", "Internal Server Error",
            "message", "Something went wrong. Please try again.",
            "path", req.getRequestURI()));
    }
}