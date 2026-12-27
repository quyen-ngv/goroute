package com.ds.goroute.exception;

import com.ds.goroute.constant.ErrorConstant;
import com.ds.goroute.constant.RequestKeyConstant;
import com.ds.goroute.dto.BaseResponse;
import com.ds.goroute.dto.ErrorViolation;
import com.ds.goroute.utils.ErrorMessages;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.List;

@RestControllerAdvice
@Slf4j
public class CommonExceptionHandler {

    private static final String OWN_PACKAGE_PREFIX = "com.ds.goroute.";

    /** Seconds a client should wait after a 503 (an upload refused for want of a free slot). */
    private static final String SERVICE_UNAVAILABLE_RETRY_AFTER_SECONDS = "5";

    private final HttpServletRequest httpServletRequest;

    public CommonExceptionHandler(HttpServletRequest httpServletRequest) {
        this.httpServletRequest = httpServletRequest;
    }

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<BaseResponse<?>> handleBusinessException(BusinessException exception) {
        BusinessError error = exception.getError();
        String message = ErrorMessages.of(error);
        error.setMessage(message);
        HttpStatus status = error.getHttpStatus() == null
                ? statusFromBusinessCode(error.getCode())
                : error.getHttpStatus();
        List<ErrorViolation> violations = error.getData() instanceof String description
                ? List.of(ErrorViolation.builder().description(description).build())
                : null;
        if (error.getData() instanceof java.util.Map<?, ?>) {
            logClientError(status, error.getCode(), message, violations);
            // Structured detail the client acts on, e.g. when a refused map search may retry.
            BaseResponse<?> body = BaseResponse.ofFailed(requestId(), error, message, null, error.getData());
            return ResponseEntity.status(status).body(body);
        }
        if (status == HttpStatus.SERVICE_UNAVAILABLE) {
            log.warn("API {} {} -> 503 code={} {}", httpServletRequest.getMethod(),
                    httpServletRequest.getRequestURI(), error.getCode(), message);
            // A busy answer, not a broken one: tell the client when to come back.
            return ResponseEntity.status(status)
                    .header(HttpHeaders.RETRY_AFTER, SERVICE_UNAVAILABLE_RETRY_AFTER_SECONDS)
                    .body(BaseResponse.ofFailed(requestId(), error, message, violations));
        }
        return response(error, message, violations, status);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<BaseResponse<?>> handleBodyValidation(MethodArgumentNotValidException exception) {
        List<ErrorViolation> errors = exception.getBindingResult().getFieldErrors().stream()
                .map(error -> violation(error.getField(), error.getDefaultMessage()))
                .toList();
        return invalidParameters(errors);
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<BaseResponse<?>> handleMethodValidation(HandlerMethodValidationException exception) {
        List<ErrorViolation> errors = exception.getParameterValidationResults().stream()
                .flatMap(result -> result.getResolvableErrors().stream()
                        .map(error -> violation(
                                result.getMethodParameter().getParameterName(),
                                error.getDefaultMessage())))
                .toList();
        return invalidParameters(errors);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<BaseResponse<?>> handleConstraintViolation(ConstraintViolationException exception) {
        List<ErrorViolation> errors = exception.getConstraintViolations().stream()
                .map(violation -> violation(
                        violation.getPropertyPath().toString(), violation.getMessage()))
                .toList();
        return invalidParameters(errors);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<BaseResponse<?>> handleMissingParameter(MissingServletRequestParameterException exception) {
        return invalidParameters(List.of(violation(
                exception.getParameterName(), "Parameter is required")));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<BaseResponse<?>> handleTypeMismatch(MethodArgumentTypeMismatchException exception) {
        return invalidParameters(List.of(violation(
                exception.getName(), "Parameter has an invalid value")));
    }

    /**
     * A required request attribute or header that never arrived. Reported like any other
     * binding failure instead of falling through to the catch-all and answering 500.
     */
    @ExceptionHandler(ServletRequestBindingException.class)
    public ResponseEntity<BaseResponse<?>> handleMissingRequestValue(ServletRequestBindingException exception) {
        return invalidParameters(List.of(violation(null, "A required request value is missing")));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<BaseResponse<?>> handleUnreadableBody(HttpMessageNotReadableException exception) {
        return invalidParameters(List.of(violation(null, "Request body is invalid")));
    }

    /**
     * Our own code throws IllegalArgumentException with a message written for the caller
     * ("URL must be a TikTok or Instagram URL"), and clients show it. The JDK and libraries
     * throw it too -- Enum.valueOf ("No enum constant com.ds.goroute.type..."), UUID.fromString,
     * NumberFormatException -- and those messages name internal classes, so they are logged
     * and answered with a generic text instead.
     */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<BaseResponse<?>> handleIllegalArgument(IllegalArgumentException exception) {
        String message = exception.getMessage();
        if (message == null || message.isBlank()) {
            message = "Invalid parameter";
        } else if (!thrownByOurCode(exception)) {
            log.debug("Rejected request with a library argument error: {}", message);
            message = "Invalid parameter";
        }
        return invalidParameters(List.of(violation(null, message)));
    }

    private static boolean thrownByOurCode(Throwable exception) {
        StackTraceElement[] trace = exception.getStackTrace();
        return trace.length > 0 && trace[0].getClassName().startsWith(OWN_PACKAGE_PREFIX);
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<BaseResponse<?>> handleAuthentication(AuthenticationException exception) {
        return response(ErrorConstant.UNAUTHORIZED, "Authentication is required", null, HttpStatus.UNAUTHORIZED);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<BaseResponse<?>> handleAccessDenied(AccessDeniedException exception) {
        return response(ErrorConstant.FORBIDDEN_ERROR, "Access denied", null, HttpStatus.FORBIDDEN);
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<BaseResponse<?>> handleResponseStatus(ResponseStatusException exception) {
        HttpStatusCode status = exception.getStatusCode();
        String message = status.is5xxServerError() ? "Internal server error" : exception.getReason();
        return response(errorCode(status), message, null, status);
    }

    @ExceptionHandler(HttpStatusCodeException.class)
    public ResponseEntity<BaseResponse<?>> handleDownstreamStatus(HttpStatusCodeException exception) {
        HttpStatusCode status = exception.getStatusCode();
        String message = status.is5xxServerError() ? "Downstream service failed" : "Downstream request was rejected";
        return response(errorCode(status), message, null, status);
    }

    @ExceptionHandler(org.springframework.web.multipart.MaxUploadSizeExceededException.class)
    public ResponseEntity<BaseResponse<?>> handleMaxUploadSize(org.springframework.web.multipart.MaxUploadSizeExceededException exception) {
        return response(ErrorConstant.FILE_TOO_LARGE,
                "File size exceeds the maximum allowed limit", null,
                HttpStatus.PAYLOAD_TOO_LARGE);
    }

    /** No controller maps the path. A client asking for a route this build lacks, not a server fault. */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<BaseResponse<?>> handleNoResource(NoResourceFoundException exception) {
        log.warn("No route for {} {}", httpServletRequest.getMethod(), httpServletRequest.getRequestURI());
        return response(ErrorConstant.NOT_FOUND, "Not found", null, HttpStatus.NOT_FOUND);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<BaseResponse<?>> handleMethodNotSupported(HttpRequestMethodNotSupportedException exception) {
        return response(ErrorConstant.BAD_REQUEST, "Method not allowed", null, HttpStatus.METHOD_NOT_ALLOWED);
    }

    /**
     * The client hung up (usually the app's 30 s receive timeout) before the response was
     * written. Nothing can be sent back and nothing broke here, so this is not a 500; a slow
     * request behind it is logged by RequestContextFilter.
     */
    @ExceptionHandler(AsyncRequestNotUsableException.class)
    public void handleClientGone(AsyncRequestNotUsableException exception) {
        log.info("Client closed the connection before {} {} was answered: {}",
                httpServletRequest.getMethod(), httpServletRequest.getRequestURI(), exception.getMessage());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<BaseResponse<?>> handleUnexpectedException(Exception exception) {
        if (isConnectionPoolTimeout(exception)) {
            return handleBusinessException(new BusinessException(ErrorConstant.SERVER_BUSY));
        }
        log.error("Unhandled API exception for {} {}",
                httpServletRequest.getMethod(), httpServletRequest.getRequestURI(), exception);
        return response(ErrorConstant.INTERNAL_SERVER_ERROR, "Internal server error", null,
                HttpStatus.INTERNAL_SERVER_ERROR);
    }

    /**
     * No pooled database connection came free in time. Hikari's exception arrives wrapped
     * differently by the transaction manager and by MyBatis, so the cause chain is what is read.
     */
    private static boolean isConnectionPoolTimeout(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof java.sql.SQLTransientConnectionException) {
                return true;
            }
        }
        return false;
    }

    private ResponseEntity<BaseResponse<?>> invalidParameters(List<ErrorViolation> errors) {
        return response(ErrorConstant.INVALID_PARAMETERS, "Invalid parameters", errors, HttpStatus.BAD_REQUEST);
    }

    private ResponseEntity<BaseResponse<?>> response(
            int code, String message, List<ErrorViolation> errors, HttpStatusCode status) {
        return response(new BusinessError(code, message), message, errors, status);
    }

    private ResponseEntity<BaseResponse<?>> response(
            BusinessError error, String message, List<ErrorViolation> errors, HttpStatusCode status) {
        logClientError(status, error.getCode(), message, errors);
        BaseResponse<?> body = BaseResponse.ofFailed(requestId(), error, message, errors);
        return ResponseEntity.status(status).body(body);
    }

    /**
     * One line per 4xx so a status in the nginx log can be traced to its business code (which of
     * REFERRAL_WINDOW_EXPIRED / REFERRAL_ALREADY_APPLIED / … a 400 was). 5xx are logged with their
     * stack trace by their own handlers. userId and appBuild come from the MDC.
     */
    private void logClientError(HttpStatusCode status, int code, String message, List<ErrorViolation> errors) {
        if (!status.is4xxClientError()) {
            return;
        }
        String detail = errors == null || errors.isEmpty() ? "" : " " + errors.stream()
                .map(violation -> violation.getField() == null
                        ? violation.getDescription()
                        : violation.getField() + ": " + violation.getDescription())
                .toList();
        log.warn("API {} {} -> {} code={} {}{}", httpServletRequest.getMethod(),
                httpServletRequest.getRequestURI(), status.value(), code, message, detail);
    }

    private String requestId() {
        Object requestId = httpServletRequest.getAttribute(RequestKeyConstant.REQUEST_ID);
        return requestId == null ? null : requestId.toString();
    }

    private ErrorViolation violation(String field, String description) {
        return ErrorViolation.builder()
                .field(toSnakeCase(field))
                .code(Integer.toString(ErrorConstant.INVALID_PARAMETERS))
                .description(description == null ? "Invalid value" : description)
                .build();
    }

    private String toSnakeCase(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String leaf = value.contains(".") ? value.substring(value.lastIndexOf('.') + 1) : value;
        return leaf.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase(java.util.Locale.ROOT);
    }

    private HttpStatus statusFromBusinessCode(int code) {
        String digits = Integer.toString(Math.abs(code));
        if (digits.length() >= 3) {
            HttpStatus resolved = HttpStatus.resolve(Integer.parseInt(digits.substring(0, 3)));
            if (resolved != null && resolved.isError()) {
                return resolved;
            }
        }
        return HttpStatus.INTERNAL_SERVER_ERROR;
    }

    private int errorCode(HttpStatusCode status) {
        return switch (status.value()) {
            case 400 -> ErrorConstant.INVALID_PARAMETERS;
            case 401 -> ErrorConstant.UNAUTHORIZED;
            case 403 -> ErrorConstant.FORBIDDEN_ERROR;
            case 404 -> ErrorConstant.NOT_FOUND;
            case 409 -> ErrorConstant.ALREADY_PROCESSED;
            default -> status.is5xxServerError()
                    ? ErrorConstant.INTERNAL_SERVER_ERROR
                    : ErrorConstant.BAD_REQUEST;
        };
    }
}
