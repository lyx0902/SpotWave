package com.spotwave.parameter.vo;

import com.spotwave.parameter.dto.UserDto;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * Authentication response containing session token and lightweight user profile.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LoginVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private String token;
    private UserDto user;
}
