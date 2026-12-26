package com.spotwave.core.controller;

import com.spotwave.ai.audit.AiAuditAspect;
import com.spotwave.ai.model.AiChatMessage;
import com.spotwave.ai.model.AiChatRequestDto;
import com.spotwave.ai.model.AiChatResponseVo;
import com.spotwave.ai.service.SpotWaveAiAssistantService;
import com.spotwave.common.result.ApiResult;
import com.spotwave.core.context.UserHolder;
import com.spotwave.parameter.dto.UserDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@Tag(name = "SpotWave AI 智能本地生活助手 (U6)")
@RestController
@RequestMapping("/ai")
@RequiredArgsConstructor
public class AiAssistantController {

    private final SpotWaveAiAssistantService assistantService;
    private final AiAuditAspect aiAuditAspect;

    @Operation(summary = "AI 智能对话（支持探店笔记 RAG + 商户/秒杀券/个人订单 Function Calling）")
    @PostMapping("/chat")
    public ApiResult<AiChatResponseVo> chat(@RequestBody AiChatRequestDto request) {
        UserDto user = UserHolder.getUser();
        Long userId = user == null ? null : user.getId();
        Integer memberLevel = user == null ? 0 : user.getLevel();
        return ApiResult.ok(assistantService.chat(userId, memberLevel, request));
    }

    @Operation(summary = "查询指定会话的 Redis 多轮对话记忆")
    @GetMapping("/history/{sessionId}")
    public ApiResult<List<AiChatMessage>> history(@PathVariable("sessionId") String sessionId) {
        return ApiResult.ok(assistantService.getHistory(UserHolder.getUserId(), sessionId));
    }

    @Operation(summary = "清空指定会话的 Redis 多轮对话记忆")
    @DeleteMapping("/history/{sessionId}")
    public ApiResult<Void> clearHistory(@PathVariable("sessionId") String sessionId) {
        assistantService.clearHistory(UserHolder.getUserId(), sessionId);
        return ApiResult.ok();
    }

    @Operation(summary = "管理端：重建优质探店笔记 RAG 向量索引")
    @PostMapping("/rag/reindex")
    public ApiResult<Map<String, Object>> reindexRag() {
        int indexed = assistantService.reindexRag();
        return ApiResult.ok(Map.of("indexedBlogs", indexed));
    }

    @Operation(summary = "管理端：查看最近 AI 调用 AOP 审计日志")
    @GetMapping("/audit/recent")
    public ApiResult<List<String>> recentAuditLogs() {
        return ApiResult.ok(aiAuditAspect.getRecentAuditRecords());
    }
}
