package com.spotwave.parameter.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDate;

/**
 * User profile update request DTO.
 */
@Data
public class UserInfoUpdateDto implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private String nickName;
    private String icon;
    private String city;
    private String introduce;
    private Boolean gender;

    @JsonFormat(pattern = "yyyy-MM-dd")
    private LocalDate birthday;
}
