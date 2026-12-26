package com.spotwave.parameter.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * Request DTO for publishing a discovery blog post.
 */
@Data
public class BlogCreateDto implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @NotNull(message = "关联商户不能为空")
    private Long shopId;

    @NotBlank(message = "笔记标题不能为空")
    private String title;

    @NotBlank(message = "笔记图片不能为空")
    private String images;

    @NotBlank(message = "笔记正文不能为空")
    private String content;
}
