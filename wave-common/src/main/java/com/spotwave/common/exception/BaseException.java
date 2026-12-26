package com.spotwave.common.exception;

import com.spotwave.common.enums.BaseCode;
import lombok.Getter;

import java.io.Serial;

/**
 * Base runtime exception for SpotWave business errors.
 */
@Getter
public class BaseException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final Integer code;
    private final String errorMessage;

    public BaseException(BaseCode baseCode) {
        super(baseCode.getMsg());
        this.code = baseCode.getCode();
        this.errorMessage = baseCode.getMsg();
    }

    public BaseException(BaseCode baseCode, String customMessage) {
        super(customMessage);
        this.code = baseCode.getCode();
        this.errorMessage = customMessage;
    }

    public BaseException(Integer code, String message) {
        super(message);
        this.code = code;
        this.errorMessage = message;
    }

    public BaseException(String message) {
        super(message);
        this.code = BaseCode.SYSTEM_ERROR.getCode();
        this.errorMessage = message;
    }

    public BaseException(Integer code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
        this.errorMessage = message;
    }

    public BaseException(BaseCode baseCode, Throwable cause) {
        super(baseCode.getMsg(), cause);
        this.code = baseCode.getCode();
        this.errorMessage = baseCode.getMsg();
    }
}
