package com.spotwave.common.exception;

import com.spotwave.common.enums.BaseCode;
import lombok.Getter;

import java.io.Serial;
import java.util.Collections;
import java.util.List;

/**
 * Validation and request parameter exception.
 */
@Getter
public class ArgumentException extends BaseException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final List<ArgumentError> argumentErrors;

    public ArgumentException(String message) {
        super(BaseCode.PARAMETER_ERROR, message);
        this.argumentErrors = Collections.emptyList();
    }

    public ArgumentException(Integer code, String message) {
        super(code, message);
        this.argumentErrors = Collections.emptyList();
    }

    public ArgumentException(String message, List<ArgumentError> argumentErrors) {
        super(BaseCode.PARAMETER_ERROR, message);
        this.argumentErrors = argumentErrors == null ? Collections.emptyList() : argumentErrors;
    }

    public ArgumentException(BaseCode baseCode, List<ArgumentError> argumentErrors) {
        super(baseCode);
        this.argumentErrors = argumentErrors == null ? Collections.emptyList() : argumentErrors;
    }
}
