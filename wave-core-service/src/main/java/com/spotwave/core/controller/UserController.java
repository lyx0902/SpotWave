package com.spotwave.core.controller;

import com.spotwave.common.constant.WaveConstants;
import com.spotwave.common.result.ApiResult;
import com.spotwave.core.context.UserHolder;
import com.spotwave.core.service.UserInfoService;
import com.spotwave.core.service.UserService;
import com.spotwave.parameter.dto.LoginFormDto;
import com.spotwave.parameter.dto.RegisterFormDto;
import com.spotwave.parameter.dto.UserDto;
import com.spotwave.parameter.dto.UserInfoUpdateDto;
import com.spotwave.parameter.vo.LoginVo;
import com.spotwave.parameter.vo.UserProfileVo;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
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

@Tag(name = "用户认证与签到统计")
@RestController
@RequestMapping("/user")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;
    private final UserInfoService userInfoService;

    @Operation(summary = "发送短信验证码")
    @PostMapping("/code")
    public ApiResult<String> sendCode(@RequestParam("phone") String phone) {
        return ApiResult.ok(userService.sendCode(phone));
    }

    @Operation(summary = "短信或密码登录")
    @PostMapping("/login")
    public ApiResult<LoginVo> login(@Valid @RequestBody LoginFormDto loginForm) {
        return ApiResult.ok(userService.login(loginForm));
    }

    @Operation(summary = "新用户注册")
    @PostMapping("/register")
    public ApiResult<LoginVo> register(@Valid @RequestBody RegisterFormDto registerForm) {
        return ApiResult.ok(userService.register(registerForm));
    }

    @Operation(summary = "退出登录")
    @PostMapping("/logout")
    public ApiResult<Void> logout(HttpServletRequest request) {
        userService.logout(request.getHeader(WaveConstants.AUTHORIZATION_HEADER));
        return ApiResult.ok();
    }

    @Operation(summary = "获取当前登录用户轻量信息")
    @GetMapping("/me")
    public ApiResult<UserDto> me() {
        return ApiResult.ok(UserHolder.getUser());
    }

    @Operation(summary = "获取当前登录用户完整资料")
    @GetMapping("/profile")
    public ApiResult<UserProfileVo> myProfile() {
        return ApiResult.ok(userService.getUserProfile(UserHolder.getUserId()));
    }

    @Operation(summary = "更新当前登录用户资料")
    @PutMapping("/info")
    public ApiResult<UserProfileVo> updateProfile(@RequestBody UserInfoUpdateDto dto, HttpServletRequest request) {
        String token = request.getHeader(WaveConstants.AUTHORIZATION_HEADER);
        return ApiResult.ok(userService.updateCurrentUserProfile(UserHolder.getUserId(), dto, token));
    }

    @Operation(summary = "根据ID查看用户公开主页资料")
    @GetMapping("/{id}")
    public ApiResult<UserProfileVo> queryUserById(@PathVariable("id") Long userId) {
        return ApiResult.ok(userService.getUserProfile(userId));
    }

    @Operation(summary = "获取指定用户详情与会员等级")
    @GetMapping("/info/{id}")
    public ApiResult<Object> queryUserInfo(@PathVariable("id") Long userId) {
        return ApiResult.ok(userInfoService.getOrCreateInfo(userId));
    }

    @Operation(summary = "每日签到并返回当月连续签到天数")
    @PostMapping("/sign")
    public ApiResult<Integer> sign() {
        return ApiResult.ok(userService.sign(UserHolder.getUserId()));
    }

    @Operation(summary = "查询当月连续签到天数")
    @GetMapping("/sign/count")
    public ApiResult<Integer> signCount() {
        return ApiResult.ok(userService.queryContinuousSignDays(UserHolder.getUserId()));
    }

    @Operation(summary = "记录UV访问并返回当日UV(HyperLogLog)")
    @PostMapping("/uv")
    public ApiResult<Long> recordUv(@RequestParam(value = "visitorKey", required = false) String visitorKey,
                                    @RequestParam(value = "date", required = false) String date,
                                    HttpServletRequest request) {
        String key = (visitorKey != null && !visitorKey.isBlank())
                ? visitorKey
                : (UserHolder.getUserId() != null ? String.valueOf(UserHolder.getUserId()) : request.getRemoteAddr());
        return ApiResult.ok(userService.recordDailyUv(key, date));
    }

    @Operation(summary = "查询指定日期UV统计")
    @GetMapping("/uv")
    public ApiResult<Long> queryUv(@RequestParam(value = "date", required = false) String date) {
        return ApiResult.ok(userService.getDailyUv(date));
    }
}
