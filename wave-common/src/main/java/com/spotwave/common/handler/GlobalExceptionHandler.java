package com.spotwave.common.handler;

import com.spotwave.common.enums.BaseCode;
import com.spotwave.common.exception.ArgumentError;
import com.spotwave.common.exception.ArgumentException;
import com.spotwave.common.exception.BaseException;
import com.spotwave.common.exception.SpotWaveFrameException;
import com.spotwave.common.result.ApiResult;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.List;

/**
 * Global REST exception advice translating SpotWave exceptions into ApiResult.
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(ArgumentException.class)
    public ApiResult<List<ArgumentError>> handleArgumentException(HttpServletRequest request, ArgumentException ex) {
        log.warn("Argument validation failed on [{} {}]: {}", request.getMethod(), request.getRequestURI(), ex.getMessage());
        return ApiResult.fail(ex.getCode(), ex.getErrorMessage(), ex.getArgumentErrors());
    }

    @ExceptionHandler(SpotWaveFrameException.class)
    public ApiResult<Void> handleFrameException(HttpServletRequest request, SpotWaveFrameException ex) {
        log.error("SpotWave framework exception on [{} {}]: code={}, msg={}",
                request.getMethod(), request.getRequestURI(), ex.getCode(), ex.getErrorMessage(), ex);
        return ApiResult.fail(ex.getCode(), ex.getErrorMessage());
    }

    @ExceptionHandler(BaseException.class)
    public ApiResult<Void> handleBaseException(HttpServletRequest request, BaseException ex) {
        log.warn("Business exception on [{} {}]: code={}, msg={}",
                request.getMethod(), request.getRequestURI(), ex.getCode(), ex.getErrorMessage());
        return ApiResult.fail(ex.getCode(), ex.getErrorMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ApiResult<List<ArgumentError>> handleMethodArgumentNotValid(HttpServletRequest request,
                                                                       MethodArgumentNotValidException ex) {
        List<ArgumentError> errors = ex.getBindingResult().getFieldErrors().stream()
                .map(err -> new ArgumentError(err.getField(), err.getDefaultMessage()))
                .toList();
        String msg = errors.isEmpty() ? BaseCode.PARAMETER_ERROR.getMsg() : errors.get(0).getMessage();
        log.warn("Request body validation failed on [{} {}]: {}", request.getMethod(), request.getRequestURI(), msg);
        return ApiResult.fail(BaseCode.PARAMETER_ERROR.getCode(), msg, errors);
    }

    @ExceptionHandler(BindException.class)
    public ApiResult<List<ArgumentError>> handleBindException(HttpServletRequest request, BindException ex) {
        List<ArgumentError> errors = ex.getBindingResult().getFieldErrors().stream()
                .map(err -> new ArgumentError(err.getField(), err.getDefaultMessage()))
                .toList();
        String msg = errors.isEmpty() ? BaseCode.PARAMETER_ERROR.getMsg() : errors.get(0).getMessage();
        log.warn("Request binding failed on [{} {}]: {}", request.getMethod(), request.getRequestURI(), msg);
        return ApiResult.fail(BaseCode.PARAMETER_ERROR.getCode(), msg, errors);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ApiResult<List<ArgumentError>> handleConstraintViolation(HttpServletRequest request,
                                                                    ConstraintViolationException ex) {
        List<ArgumentError> errors = ex.getConstraintViolations().stream()
                .map(v -> new ArgumentError(v.getPropertyPath().toString(), v.getMessage()))
                .toList();
        String msg = errors.isEmpty() ? BaseCode.PARAMETER_ERROR.getMsg() : errors.get(0).getMessage();
        log.warn("Constraint violation on [{} {}]: {}", request.getMethod(), request.getRequestURI(), msg);
        return ApiResult.fail(BaseCode.PARAMETER_ERROR.getCode(), msg, errors);
    }

    @ExceptionHandler({MissingServletRequestParameterException.class, HttpMessageNotReadableException.class})
    public ApiResult<Void> handleMalformedRequest(HttpServletRequest request, Exception ex) {
        log.warn("Malformed request on [{} {}]: {}", request.getMethod(), request.getRequestURI(), ex.getMessage());
        return ApiResult.fail(BaseCode.PARAMETER_ERROR.getCode(), "请求参数缺失或JSON格式错误");
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ApiResult<Void> handleMethodNotSupported(HttpServletRequest request,
                                                    HttpRequestMethodNotSupportedException ex) {
        log.warn("Unsupported HTTP method on [{} {}]: {}", request.getMethod(), request.getRequestURI(), ex.getMethod());
        return ApiResult.fail(BaseCode.METHOD_NOT_ALLOWED);
    }

    @ExceptionHandler(Exception.class)
    public ApiResult<Void> handleUnexpectedException(HttpServletRequest request, Exception ex) {
        log.error("Unhandled exception on [{} {}]", request.getMethod(), request.getRequestURI(), ex);
        return ApiResult.fail(BaseCode.SYSTEM_ERROR);
    }
}
