package com.spotwave.mq.common.codec;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.TypeReference;
import com.spotwave.mq.common.message.MessageExtend;

/**
 * Fastjson2 codec for serializing and deserializing {@link MessageExtend}.
 */
public final class MessageJsonCodec {

    private MessageJsonCodec() {
    }

    public static <T> String serialize(MessageExtend<T> message) {
        return JSON.toJSONString(message);
    }

    public static <T> MessageExtend<T> deserialize(String json, Class<T> payloadClass) {
        return JSON.parseObject(json, new TypeReference<MessageExtend<T>>(payloadClass) {
        });
    }
}
