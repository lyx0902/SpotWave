package com.spotwave.parameter.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * Front-loaded seckill qualification access token VO.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SeckillAccessTokenVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long voucherId;
    private String accessToken;
    private Long expireAtEpochMs;
    private Long ttlSeconds;
}
