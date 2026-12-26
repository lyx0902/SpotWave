package com.spotwave.core.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.spotwave.core.entity.RollbackFailureLog;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface RollbackFailureLogMapper extends BaseMapper<RollbackFailureLog> {
}
