package com.spotwave.core.controller;

import com.spotwave.ai.audit.AiAuditAspect;
import com.spotwave.ai.model.AiChatMessage;
import com.spotwave.ai.model.AiChatRequestDto;
import com.spotwave.ai.model.AiChatResponseVo;
import com.spotwave.ai.service.SpotWaveAiAssistantService;
import com.spotwave.common.enums.BaseCode;
import com.spotwave.common.exception.BaseException;
import com.spotwave.common.result.ApiResult;
import com.spotwave.core.context.UserHolder;
import com.spotwave.core.security.RequireRole;
import com.spotwave.parameter.dto.UserDto;
import com.spotwave.redis.ratelimit.aspect.WaveRateLimitAspect;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletResponse;
import com.alibaba.fastjson2.JSON;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Tag(name = "SpotWave AI 智能本地生活助手 (U6)")
@RestController
@RequestMapping("/ai")
@RequiredArgsConstructor
public class AiAssistantController {

    private final SpotWaveAiAssistantService assistantService;
    private final AiAuditAspect aiAuditAspect;

    @Operation(summary = "AI 智能对话（支持探店笔记 RAG + 商户/秒杀券/个人订单 Function Calling）")
    @PostMapping("/chat")
    public ApiResult<AiChatResponseVo> chat(@RequestBody AiChatRequestDto request,
                                            HttpServletRequest httpRequest) {
        UserDto user = UserHolder.getUser();
        if (expiredLogin(user, httpRequest)) throw new BaseException(BaseCode.UNAUTHORIZED);
        Long userId = user == null ? null : user.getId();
        Integer memberLevel = user == null ? 0 : user.getLevel();
        String clientIp = WaveRateLimitAspect.resolveClientIp(httpRequest);
        return ApiResult.ok(assistantService.chatWithContext(userId, memberLevel, clientIp, request, null, guestScope(user, httpRequest)));
    }

    @PostMapping(value = "/chat/stream", produces = "application/x-ndjson")
    public void stream(@RequestBody AiChatRequestDto request, HttpServletRequest httpRequest,
                       HttpServletResponse response) throws IOException {
        UserDto user = UserHolder.getUser();
        if (expiredLogin(user, httpRequest)) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            return;
        }
        response.setContentType("application/x-ndjson;charset=UTF-8");
        response.setHeader("Cache-Control", "no-store, no-transform");
        response.setHeader("X-Accel-Buffering", "no");
        var output = response.getOutputStream();
        java.util.function.Consumer<Object> send = event -> {
            try {
                output.write(JSON.toJSONBytes(event));
                output.write('\n');
                output.flush();
            } catch (IOException ex) {
                throw new UncheckedIOException(ex);
            }
        };
        try {
            var result = assistantService.chatWithContext(user == null ? null : user.getId(),
                    user == null ? 0 : user.getLevel(), WaveRateLimitAspect.resolveClientIp(httpRequest),
                    request, text -> send.accept(Map.of("type", text.isEmpty() ? "reset" : "delta", "text", text)),
                    guestScope(user, httpRequest));
            send.accept(Map.of("type", "done", "data", result));
        } catch (BaseException ex) {
            send.accept(Map.of("type", "error", "message", ex.getMessage()));
        } catch (UncheckedIOException disconnected) {
            throw disconnected.getCause();
        } catch (RuntimeException ex) {
            send.accept(Map.of("type", "error", "message", "AI 服务异常，请稍后重试"));
        }
    }

    @Operation(summary = "查询指定会话的 Redis 多轮对话记忆")
    @GetMapping("/history/{sessionId}")
    public ApiResult<List<AiChatMessage>> history(@PathVariable("sessionId") String sessionId) {
        return ApiResult.ok(assistantService.getHistory(requireLoginUserId(), sessionId));
    }

    @Operation(summary = "清空指定会话的 Redis 多轮对话记忆")
    @DeleteMapping("/history/{sessionId}")
    public ApiResult<Void> clearHistory(@PathVariable("sessionId") String sessionId) {
        assistantService.clearHistory(requireLoginUserId(), sessionId);
        return ApiResult.ok();
    }

    @Operation(summary = "管理端：重建优质探店笔记 RAG 向量索引")
    @RequireRole({"ADMIN"})
    @PostMapping("/rag/reindex")
    public ApiResult<Map<String, Object>> reindexRag() {
        int indexed = assistantService.reindexRag();
        return ApiResult.ok(Map.of("indexedBlogs", indexed));
    }

    @Operation(summary = "管理端：查看最近 AI 调用 AOP 审计日志")
    @RequireRole({"ADMIN"})
    @GetMapping("/audit/recent")
    public ApiResult<List<String>> recentAuditLogs() {
        return ApiResult.ok(aiAuditAspect.getRecentAuditRecords());
    }

    private boolean expiredLogin(UserDto user, HttpServletRequest request) {
        String auth = request.getHeader("Authorization");
        return user == null && auth != null && !auth.isBlank();
    }

    private UUID guestScope(UserDto user, HttpServletRequest request) {
        if (user != null) return null;
        var session = request.getSession();
        synchronized (session) {
            if (session.getAttribute("aiGuestScope") instanceof UUID id) return id;
            UUID id = UUID.randomUUID();
            session.setAttribute("aiGuestScope", id);
            return id;
        }
    }

    private Long requireLoginUserId() {
        Long userId = UserHolder.getUserId();
        if (userId == null) {
            throw new BaseException(BaseCode.UNAUTHORIZED, "请先登录后查看或清理 AI 对话历史");
        }
        return userId;
    }
}
