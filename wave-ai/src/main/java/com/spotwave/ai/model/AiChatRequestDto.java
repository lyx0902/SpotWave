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
public class AiChatRequestDto implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private String sessionId;
    private String message;
    private Double x;
    private Double y;
}
