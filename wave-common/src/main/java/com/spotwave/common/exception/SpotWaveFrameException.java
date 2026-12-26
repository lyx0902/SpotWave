package com.spotwave.common.exception;

import com.spotwave.common.enums.BaseCode;

import java.io.Serial;

/**
 * Framework-level exception thrown by SpotWave distributed infrastructure components.
 */
public class SpotWaveFrameException extends BaseException {

    @Serial
    private static final long serialVersionUID = 1L;

    public SpotWaveFrameException(BaseCode baseCode) {
        super(baseCode);
    }

    public SpotWaveFrameException(BaseCode baseCode, String customMessage) {
        super(baseCode, customMessage);
    }

    public SpotWaveFrameException(BaseCode baseCode, Throwable cause) {
        super(baseCode, cause);
    }

    public SpotWaveFrameException(Integer code, String message) {
        super(code, message);
    }

    public SpotWaveFrameException(Integer code, String message, Throwable cause) {
        super(code, message, cause);
    }

    public SpotWaveFrameException(String message) {
        super(BaseCode.SYSTEM_ERROR, message);
    }

    public SpotWaveFrameException(String message, Throwable cause) {
        super(BaseCode.SYSTEM_ERROR.getCode(), message, cause);
    }
}
