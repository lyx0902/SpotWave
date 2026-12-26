package com.spotwave.parameter.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * Request DTO for posting a comment on a discovery blog.
 */
@Data
public class BlogCommentCreateDto implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @NotNull(message = "笔记ID不能为空")
    private Long blogId;

    private Long parentId = 0L;

    private Long answerId = 0L;

    @NotBlank(message = "评论内容不能为空")
    private String content;
}
