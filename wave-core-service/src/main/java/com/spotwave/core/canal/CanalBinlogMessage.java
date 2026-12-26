package com.spotwave.core.canal;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;
import java.util.Map;

/**
 * Standard Canal FlatMessage Binlog event payload (U4).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CanalBinlogMessage implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long id;
    private String database;
    private String table;
    /**
     * INSERT, UPDATE, DELETE, ALTER, etc.
     */
    private String type;
    private Boolean isDdl;
    private Long ts;
    private List<Map<String, String>> data;
    private List<Map<String, String>> old;
}
