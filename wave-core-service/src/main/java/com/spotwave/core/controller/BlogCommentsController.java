package com.spotwave.core.controller;

import com.spotwave.common.result.ApiResult;
import com.spotwave.core.context.UserHolder;
import com.spotwave.core.entity.BlogComments;
import com.spotwave.core.service.BlogCommentsService;
import com.spotwave.parameter.dto.BlogCommentCreateDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "笔记评论")
@RestController
@RequestMapping("/blog-comments")
@RequiredArgsConstructor
public class BlogCommentsController {

    private final BlogCommentsService blogCommentsService;

    @Operation(summary = "发表探店笔记评论")
    @PostMapping
    public ApiResult<BlogComments> postComment(@Valid @RequestBody BlogCommentCreateDto dto) {
        return ApiResult.ok(blogCommentsService.postComment(UserHolder.getUserId(), dto));
    }

    @Operation(summary = "按笔记ID查询评论列表")
    @GetMapping("/list/{blogId}")
    public ApiResult<List<BlogComments>> listByBlog(@PathVariable("blogId") Long blogId) {
        return ApiResult.ok(blogCommentsService.listByBlogId(blogId));
    }
}
