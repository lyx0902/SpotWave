package com.spotwave.core.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.spotwave.core.entity.UserInfo;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface UserInfoMapper extends BaseMapper<UserInfo> {

    @Update("UPDATE tb_user_info SET fans = GREATEST(0, fans + #{delta}), update_time = NOW() WHERE user_id = #{userId}")
    int adjustFansAtomically(@Param("userId") Long userId, @Param("delta") int delta);

    @Update("UPDATE tb_user_info SET followee = GREATEST(0, followee + #{delta}), update_time = NOW() WHERE user_id = #{userId}")
    int adjustFolloweeAtomically(@Param("userId") Long userId, @Param("delta") int delta);
}
