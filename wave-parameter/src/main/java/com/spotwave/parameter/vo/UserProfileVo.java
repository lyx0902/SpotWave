package com.spotwave.parameter.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDate;

/**
 * Full user profile view including member tier and social counters.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserProfileVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long id;
    private String phone;
    private String nickName;
    private String icon;
    private String city;
    private String introduce;
    private Integer fans;
    private Integer followee;
    private Boolean gender;

    @JsonFormat(pattern = "yyyy-MM-dd")
    private LocalDate birthday;

    private Integer credits;
    private Integer level;
    private Integer continuousSignDays;
}
