package com.spotwave.parameter.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * Cursor-based scroll pagination result used for social feed timelines.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ScrollResultVo<T> implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private List<T> list;
    private Long minTime;
    private Integer offset;
}
