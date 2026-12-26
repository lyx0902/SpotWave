package com.spotwave.common.exception;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * Single field validation error detail.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ArgumentError implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private String field;
    private String message;
}
