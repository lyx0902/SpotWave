package com.spotwave.core.controller;

import com.spotwave.common.result.ApiResult;
import com.spotwave.core.context.UserHolder;
import com.spotwave.core.service.FollowService;
import com.spotwave.parameter.dto.UserDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "关注与共同关注")
@RestController
@RequestMapping("/follow")
@RequiredArgsConstructor
public class FollowController {

    private final FollowService followService;

    @Operation(summary = "关注或取消关注指定用户")
    @PutMapping("/{id}/{isFollow}")
    public ApiResult<Void> follow(@PathVariable("id") Long followUserId,
                                  @PathVariable("isFollow") Boolean isFollow) {
        followService.follow(UserHolder.getUserId(), followUserId, isFollow);
        return ApiResult.ok();
    }

    @Operation(summary = "查询是否已关注指定用户")
    @GetMapping("/or/not/{id}")
    public ApiResult<Boolean> isFollow(@PathVariable("id") Long followUserId) {
        return ApiResult.ok(followService.isFollow(UserHolder.getUserId(), followUserId));
    }

    @Operation(summary = "查询当前用户与目标用户的共同关注列表")
    @GetMapping("/common/{id}")
    public ApiResult<List<UserDto>> commonFollows(@PathVariable("id") Long targetUserId) {
        return ApiResult.ok(followService.commonFollows(UserHolder.getUserId(), targetUserId));
    }
}
