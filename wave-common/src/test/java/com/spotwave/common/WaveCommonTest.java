package com.spotwave.common;

import com.spotwave.common.enums.BaseCode;
import com.spotwave.common.enums.OrderStatus;
import com.spotwave.common.exception.ArgumentError;
import com.spotwave.common.exception.ArgumentException;
import com.spotwave.common.result.ApiResult;
import com.spotwave.common.util.DateUtils;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WaveCommonTest {

    @Test
    void apiResultShouldWrapSuccessAndFailure() {
        ApiResult<String> ok = ApiResult.ok("spotwave");
        assertTrue(ok.getSuccess());
        assertEquals(200, ok.getCode());
        assertEquals("spotwave", ok.getData());

        ApiResult<Void> fail = ApiResult.fail(BaseCode.SECKILL_REPEAT_ORDER);
        assertFalse(fail.getSuccess());
        assertEquals(BaseCode.SECKILL_REPEAT_ORDER.getCode(), fail.getCode());
    }

    @Test
    void orderStatusAndExceptionsShouldWorkConsistently() {
        assertTrue(OrderStatus.UNPAID.canCancel());
        assertTrue(OrderStatus.PAID.canCancel());
        assertFalse(OrderStatus.CANCELLED.canCancel());

        ArgumentException ex = new ArgumentException("invalid input",
                List.of(new ArgumentError("voucherId", "cannot be null")));
        assertEquals(BaseCode.PARAMETER_ERROR.getCode(), ex.getCode());
        assertEquals(1, ex.getArgumentErrors().size());
    }

    @Test
    void dateUtilsShouldConvertEpochAndFormat() {
        LocalDateTime now = DateUtils.now();
        long epochSec = DateUtils.toEpochSecond(now);
        assertTrue(epochSec > 0);
        assertNotNull(DateUtils.formatTodayCompact());
        assertEquals(8, DateUtils.formatTodayCompact().length());
    }
}
