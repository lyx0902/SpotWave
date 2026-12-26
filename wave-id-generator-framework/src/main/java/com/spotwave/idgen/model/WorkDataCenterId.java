package com.spotwave.idgen.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * Coordinates identifying a single Snowflake generator node.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class WorkDataCenterId implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private long datacenterId;
    private long workerId;
}
