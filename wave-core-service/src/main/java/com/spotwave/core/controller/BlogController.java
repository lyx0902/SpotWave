package com.spotwave.core.controller;

import com.spotwave.common.result.ApiResult;
import com.spotwave.core.context.UserHolder;
import com.spotwave.core.entity.Blog;
import com.spotwave.core.service.BlogService;
import com.spotwave.parameter.dto.BlogCreateDto;
import com.spotwave.parameter.dto.UserDto;
import com.spotwave.parameter.vo.ScrollResultVo;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "探店笔记与Feed流")
@RestController
@RequestMapping("/blog")
@RequiredArgsConstructor
public class BlogController {

    private final BlogService blogService;

    @Operation(summary = "发布探店笔记并推送粉丝Feed流")
    @PostMapping
    public ApiResult<Long> saveBlog(@Valid @RequestBody BlogCreateDto dto) {
        return ApiResult.ok(blogService.saveBlog(UserHolder.getUserId(), dto));
    }

    @Operation(summary = "点赞或取消点赞探店笔记")
    @PutMapping("/like/{id}")
    public ApiResult<Boolean> likeBlog(@PathVariable("id") Long id) {
        return ApiResult.ok(blogService.toggleLikeBlog(id, UserHolder.getUserId()));
    }

    @Operation(summary = "查询当前用户发布的笔记")
    @GetMapping("/of/me")
    public ApiResult<List<Blog>> queryMyBlog(@RequestParam(value = "current", defaultValue = "1") Integer current) {
        return ApiResult.ok(blogService.queryUserBlogs(UserHolder.getUserId(), current));
    }

    @Operation(summary = "查询指定用户发布的笔记")
    @GetMapping("/of/user")
    public ApiResult<List<Blog>> queryUserBlog(
            @RequestParam("id") Long userId,
            @RequestParam(value = "current", defaultValue = "1") Integer current) {
        return ApiResult.ok(blogService.queryUserBlogs(userId, current));
    }

    @Operation(summary = "分页查询热门探店笔记")
    @GetMapping("/hot")
    public ApiResult<List<Blog>> queryHotBlog(@RequestParam(value = "current", defaultValue = "1") Integer current) {
        return ApiResult.ok(blogService.queryHotBlog(current));
    }

    @Operation(summary = "查询探店笔记详情")
    @GetMapping("/{id}")
    public ApiResult<Blog> queryBlogById(@PathVariable("id") Long id) {
        return ApiResult.ok(blogService.queryBlogById(id));
    }

    @Operation(summary = "查询笔记TopN点赞用户榜(ZSet)")
    @GetMapping("/likes/{id}")
    public ApiResult<List<UserDto>> queryBlogLikes(
            @PathVariable("id") Long id,
            @RequestParam(value = "topN", defaultValue = "5") Integer topN) {
        return ApiResult.ok(blogService.queryTopBlogLikes(id, topN));
    }

    @Operation(summary = "滚动分页查询关注博主的Feed流")
    @GetMapping("/of/follow")
    public ApiResult<ScrollResultVo<Blog>> queryBlogOfFollow(
            @RequestParam(value = "lastId", required = false) Long max,
            @RequestParam(value = "offset", defaultValue = "0") Integer offset) {
        return ApiResult.ok(blogService.queryBlogOfFollow(UserHolder.getUserId(), max, offset));
    }
}
