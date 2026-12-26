package com.spotwave.parameter.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * Login form supporting SMS code or password authentication.
 */
@Data
public class LoginFormDto implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @NotBlank(message = "手机号不能为空")
    private String phone;

    private String code;

    private String password;
}
