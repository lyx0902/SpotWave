package com.spotwave.core.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.spotwave.core.entity.BlogComments;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface BlogCommentsMapper extends BaseMapper<BlogComments> {
}
