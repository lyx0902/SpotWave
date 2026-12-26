package com.spotwave.common.result;

import com.spotwave.common.enums.BaseCode;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * Unified REST API response envelope for SpotWave.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ApiResult<T> implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Integer code;
    private Boolean success;
    private String message;
    private T data;
    private Long total;
    private Long timestamp;

    public static <T> ApiResult<T> ok() {
        return ApiResult.<T>builder()
                .code(BaseCode.SUCCESS.getCode())
                .success(Boolean.TRUE)
                .message(BaseCode.SUCCESS.getMsg())
                .timestamp(System.currentTimeMillis())
                .build();
    }

    public static <T> ApiResult<T> ok(T data) {
        return ApiResult.<T>builder()
                .code(BaseCode.SUCCESS.getCode())
                .success(Boolean.TRUE)
                .message(BaseCode.SUCCESS.getMsg())
                .data(data)
                .timestamp(System.currentTimeMillis())
                .build();
    }

    public static <T> ApiResult<List<T>> ok(List<T> data, Long total) {
        return ApiResult.<List<T>>builder()
                .code(BaseCode.SUCCESS.getCode())
                .success(Boolean.TRUE)
                .message(BaseCode.SUCCESS.getMsg())
                .data(data)
                .total(total)
                .timestamp(System.currentTimeMillis())
                .build();
    }

    public static <T> ApiResult<T> fail(String message) {
        return fail(BaseCode.SYSTEM_ERROR.getCode(), message);
    }

    public static <T> ApiResult<T> fail(BaseCode baseCode) {
        BaseCode resolved = baseCode == null ? BaseCode.SYSTEM_ERROR : baseCode;
        return fail(resolved.getCode(), resolved.getMsg());
    }

    public static <T> ApiResult<T> fail(Integer code, String message) {
        return ApiResult.<T>builder()
                .code(code)
                .success(Boolean.FALSE)
                .message(message)
                .timestamp(System.currentTimeMillis())
                .build();
    }

    public static <T> ApiResult<T> fail(Integer code, String message, T data) {
        return ApiResult.<T>builder()
                .code(code)
                .success(Boolean.FALSE)
                .message(message)
                .data(data)
                .timestamp(System.currentTimeMillis())
                .build();
    }
}
