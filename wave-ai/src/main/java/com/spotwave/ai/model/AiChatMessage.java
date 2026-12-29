package com.spotwave.ai.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiChatMessage implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private String role;
    private String content;
    private String fallbackReason;
    private String provider;
    private String model;
    private Long timestamp;
}
