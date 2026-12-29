package com.spotwave.core.controller;

import com.alibaba.fastjson2.JSON;
import com.spotwave.ai.tool.AiToolRegistry;
import com.spotwave.core.ai.SpotWaveAiDataProviderImpl;
import com.spotwave.core.service.AutoIssueVoucherService;
import com.spotwave.core.service.VoucherOrderService;
import com.spotwave.parameter.vo.VoucherOrderVo;
import com.spotwave.parameter.vo.VoucherSubscribeStatusVo;
import org.junit.jupiter.api.Test;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PersonalToolTest {
    @Test void restrictToCurrentOwnerAndOnlySendStatusAndPublicVoucherId() {
        var orders = mock(VoucherOrderService.class);
        var subscriptions = mock(AutoIssueVoucherService.class);
        var data = new SpotWaveAiDataProviderImpl(null, null, null, null, null, orders, subscriptions, null);
        var registry = new AiToolRegistry(data);
        var guest = registry.invokeTool(AiToolRegistry.TOOL_USER_ORDERS_SUBS, "{}", null, 0, null, null);
        assertFalse(JSON.parseObject(guest).getBooleanValue("authenticated"));
        verifyNoInteractions(orders, subscriptions);

        when(orders.queryOrders(any())).thenReturn(List.of(
                VoucherOrderVo.builder().id(7654321L).userId(1000L).voucherId(2001L).statusDesc("已支付").build(),
                VoucherOrderVo.builder().userId(1001L).voucherId(2002L).statusDesc("其他用户").build()));
        when(subscriptions.listUserSubscriptions(1000L)).thenReturn(List.of(
                VoucherSubscribeStatusVo.builder().userId(1000L).voucherId(2003L).subscribed(true).statusDesc("已订阅").build(),
                VoucherSubscribeStatusVo.builder().userId(1001L).voucherId(2004L).subscribed(true).statusDesc("其他用户").build(),
                VoucherSubscribeStatusVo.builder().userId(1000L).voucherId(2005L).subscribed(false).statusDesc("已取消").build()));
        String result = registry.invokeTool(AiToolRegistry.TOOL_USER_ORDERS_SUBS, "{\"userId\":1001}", 1000L, 0, null, null);
        verify(orders).queryOrders(argThat(q -> q.getUserId().equals(1000L)));
        assertEquals(JSON.parseObject("""
                {"authenticated":true,"orders":[{"voucherId":2001,"statusDesc":"已支付"}],
                "subscriptions":[{"voucherId":2003,"statusDesc":"已订阅"}]}
                """), JSON.parseObject(result));
    }
}
