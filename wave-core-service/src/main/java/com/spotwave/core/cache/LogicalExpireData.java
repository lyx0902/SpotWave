package com.spotwave.core.cache;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * Wrapper carrying cached payload together with its logical expiration epoch second.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class LogicalExpireData<T> implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private T data;
    private Long expireEpochSecond;

    public boolean isExpired(long nowEpochSecond) {
        return expireEpochSecond != null && expireEpochSecond <= nowEpochSecond;
    }
}
