package com.spotwave.core.controller;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.spotwave.ai.client.OpenAiCompatibleLlmClient;
import com.spotwave.ai.config.WaveAiProperties;
import com.spotwave.ai.memory.RedisConversationMemory;
import com.spotwave.ai.model.AiChatRequestDto;
import com.spotwave.ai.rag.BlogRagService;
import com.spotwave.ai.service.SpotWaveAiAssistantService;
import com.spotwave.ai.spi.SpotWaveAiDataProvider;
import com.spotwave.ai.tool.AiToolRegistry;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

class AiStreamTest {
    private final WaveAiProperties config = new WaveAiProperties();
    private final SpotWaveAiDataProvider provider = mock(SpotWaveAiDataProvider.class);
    private final List<JSONObject> requests = new CopyOnWriteArrayList<>();
    private final AiChatRequestDto question = AiChatRequestDto.builder()
            .sessionId("test-session").message("我的订单").build();
    private HttpServer model;
    private SpotWaveAiAssistantService service;
    private final CountDownLatch release = new CountDownLatch(1);
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private volatile String mode = "normal";

    @BeforeEach void setup() throws IOException {
        model = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        model.createContext("/v1/chat/completions", this::respond);
        model.setExecutor(executor);
        model.start();
        config.setBaseUrl("http://127.0.0.1:" + model.getAddress().getPort() + "/v1");
        config.setApiKey("mock-only");
        config.setProvider("mock");
        config.setChatModel("demo");
        var client = new OpenAiCompatibleLlmClient(config);
        service = new SpotWaveAiAssistantService(config, client, new AiToolRegistry(provider),
                new BlogRagService(client, provider, null), new RedisConversationMemory(null, config), null, provider);
    }

    @AfterEach void stop() {
        release.countDown();
        model.stop(0);
        executor.shutdownNow();
    }

    private void respond(HttpExchange exchange) throws IOException {
        try (exchange) {
            var body = JSON.parseObject(exchange.getRequestBody().readAllBytes());
            requests.add(body);
            if (!"Bearer mock-only".equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
                exchange.sendResponseHeaders(400, -1);
                return;
            }
            if (mode.startsWith("status")) {
                exchange.sendResponseHeaders(Integer.parseInt(mode.substring(6)), -1);
                return;
            }
            if (!body.getBooleanValue("stream")) {
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, 0);
                exchange.getResponseBody().write("""
                        {"choices":[{"message":{"content":"普通回答"}}]}
                        """.getBytes(UTF_8));
                return;
            }
            exchange.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
            exchange.sendResponseHeaders(200, 0);
            if (mode.equals("slowTools")) {
                try {
                    Thread.sleep(700);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
            if ((mode.equals("tools") || mode.equals("slowTools")) && requests.size() <= 3) {
                send(exchange, """
                        {"tool_calls":[{"index":0,"id":"t","function":{"name":"query_available_seckill_vouchers","arguments":"{\\"shopId\\":"}}]}
                        """);
                send(exchange, """
                        {"tool_calls":[{"index":0,"function":{"arguments":"5}"}}]}
                        """);
            } else {
                send(exchange, "{\"content\":\"你好\"}");
                if (mode.equals("broken")) return;
                if (mode.equals("stall") || mode.equals("gate")) {
                    try {
                        release.await(6, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
                send(exchange, "{\"content\":\"，上海\"}");
            }
            exchange.getResponseBody().write("data: [DONE]\n\n".getBytes(UTF_8));
        }
    }

    private void send(HttpExchange exchange, String delta) throws IOException {
        String line = "data: {\"model\":\"demo-versioned\",\"choices\":[{\"delta\":" + delta.trim() + "}]}\n\n";
        exchange.getResponseBody().write(line.getBytes(UTF_8));
        exchange.getResponseBody().flush();
    }

    @Test void firstChunkArrivesBeforeModelFinishes() throws Exception {
        mode = "gate";
        var chunks = new LinkedBlockingQueue<String>();
        var result = executor.submit(() -> service.stream(1L, 0, null, question, chunks::add));
        assertEquals("你好", chunks.poll(3, TimeUnit.SECONDS));
        assertFalse(result.isDone());
        release.countDown();
        var response = result.get(3, TimeUnit.SECONDS);
        assertEquals("你好，上海", response.getReply());
        assertEquals("mock", response.getProvider());
        assertNull(response.getFallbackReason());
        assertEquals("demo-versioned", response.getModel());
        assertEquals("demo-versioned", service.getHistory(1L, "test-session").get(1).getModel());
    }

    @Test void toolFragmentsAndFinalRound() {
        mode = "tools";
        var result = service.stream(1L, 0, null, question, text -> {});
        assertEquals("你好，上海", result.getReply());
        assertEquals(4, requests.size());
        assertFalse(requests.get(3).containsKey("tools"));
        verify(provider, times(3)).queryAvailableSeckillVouchers(5L, null, 0);
        assertTrue(requests.get(1).getString("messages").contains("tool_call_id"));
    }

    @Test void toolRoundsShareOneDeadline() {
        mode = "slowTools";
        config.setTotalTimeoutSeconds(2);
        config.setTimeoutSeconds(10);
        var response = service.stream(1L, 0, null, question, text -> {});
        assertEquals("TIMEOUT", response.getFallbackReason());
        assertTrue(requests.size() >= 2 && requests.size() <= 3);
        assertTrue(response.getLatencyMs() < 3500);
    }

    @Test void stalledBodyObeysTotalBudgetAndOnlyFinalAnswerIsSaved() {
        mode = "stall";
        config.setTotalTimeoutSeconds(1);
        var response = assertTimeoutPreemptively(Duration.ofSeconds(3),
                () -> service.stream(1L, 0, null, question, text -> {}));
        assertEquals("TIMEOUT", response.getFallbackReason());
        var saved = service.getHistory(1L, "test-session");
        assertEquals(2, saved.size());
        assertEquals("TIMEOUT", saved.get(1).getFallbackReason());
        assertFalse(saved.get(1).getContent().contains("你好"));
    }

    @Test void noKeyAndFailureReasons() {
        config.setApiKey("");
        assertEquals("NO_KEY", service.stream(null, 0, null, question, text -> {}).getFallbackReason());
        assertTrue(requests.isEmpty());
        config.setApiKey("mock-only");
        for (var entry : Map.of("status401", "AUTH", "status429", "RATE_LIMIT",
                "status503", "UNAVAILABLE", "broken", "UNAVAILABLE").entrySet()) {
            mode = entry.getKey();
            var response = service.stream(null, 0, null, question, text -> {});
            assertEquals(entry.getValue(), response.getFallbackReason());
            assertEquals("spotwave-local-rag", response.getProvider());
            assertTrue(response.getReply().contains("登录"));
        }
    }

    @Test void sameSessionIdIsScopedByAuthenticatedUserAndGuestSession() {
        config.setApiKey("");
        UUID visitor = UUID.randomUUID();
        service.chatWithContext(1000L, 0, "127.0.0.1", question, null, visitor);
        assertEquals(2, service.getHistory(1000L, "test-session").size());
        assertTrue(service.getHistory(1001L, "test-session").isEmpty());
        service.clearHistory(1001L, "test-session");
        assertEquals(2, service.getHistory(1000L, "test-session").size());
        config.setApiKey("mock-only");
        for (UUID scope : List.of(visitor, visitor, UUID.randomUUID())) {
            service.chatWithContext(null, 0, "127.0.0.1", question, null, scope);
        }
        assertEquals(List.of(2, 4, 2), requests.stream().map(r -> r.getJSONArray("messages").size()).toList());
        verify(provider, never()).queryUserOrdersAndSubscriptions(null);
    }

    @Test void expiredLoginDoesNotStartGuestStream() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(new AiAssistantController(service, null)).build();
        var response = mvc.perform(post("/ai/chat/stream").header("Authorization", "expired-session")
                .contentType("application/json").content(JSON.toJSONString(question))).andReturn().getResponse();
        assertEquals(401, response.getStatus());
        assertTrue(requests.isEmpty());
    }

    @Test void personalFollowUpForcesFreshToolReadWhenModelSkipsTool() {
        when(provider.queryUserOrdersAndSubscriptions(1000L)).thenReturn(Map.of(
                "authenticated", true,
                "orders", List.of(Map.of("voucherId", 2001L, "statusDesc", "已支付")),
                "subscriptions", List.of()
        ));
        // Turn 1 seeds conversation history for user 1000
        service.stream(1000L, 8, "127.0.0.1", question, text -> {});
        requests.clear();
        var chunks = new CopyOnWriteArrayList<String>();
        // Turn 2 follow-up: mock model returns direct text without tool_calls -> service must reset draft and enforce live read
        var followUp = AiChatRequestDto.builder().sessionId("test-session").message("我现在还有生效中的到券提醒订阅吗？").build();
        var response = service.stream(1000L, 8, "127.0.0.1", followUp, chunks::add);
        assertNull(response.getFallbackReason());
        assertTrue(response.getToolsInvoked().contains(AiToolRegistry.TOOL_USER_ORDERS_SUBS));
        assertTrue(chunks.contains(""), "Unverified draft must be reset before refreshed synthesis");
        assertEquals(2, requests.size(), "Expected initial round + refreshed tool-less synthesis round");
        assertTrue(requests.get(1).getString("messages").contains("call_live_personal"));
        assertFalse(requests.get(1).containsKey("tools"));
        verify(provider, times(1)).queryUserOrdersAndSubscriptions(1000L);
    }

    @Test void mvcStreamingAndLegacyJson() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(new AiAssistantController(service, null)).build();
        var response = mvc.perform(post("/ai/chat/stream").contentType("application/json")
                .content(JSON.toJSONString(question))).andReturn().getResponse();
        assertEquals("no", response.getHeader("X-Accel-Buffering"));
        var events = response.getContentAsString(UTF_8).lines().map(JSON::parseObject).toList();
        assertEquals(List.of("delta", "delta", "done"), events.stream().map(o -> o.getString("type")).toList());
        assertEquals("你好，上海", events.get(2).getJSONObject("data").getString("reply"));
        var legacy = mvc.perform(post("/ai/chat").contentType("application/json")
                .content(JSON.toJSONString(question))).andReturn().getResponse();
        assertEquals("普通回答", JSON.parseObject(legacy.getContentAsString(UTF_8))
                .getJSONObject("data").getString("reply"));
    }
}
