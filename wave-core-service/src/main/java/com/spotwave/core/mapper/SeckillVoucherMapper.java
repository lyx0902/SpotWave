package com.spotwave.core.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.spotwave.core.entity.SeckillVoucher;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface SeckillVoucherMapper extends BaseMapper<SeckillVoucher> {

    @Update("UPDATE tb_seckill_voucher SET stock = stock - 1, update_time = NOW() WHERE voucher_id = #{voucherId} AND stock > 0")
    int deductStock(@Param("voucherId") Long voucherId);

    @Update("UPDATE tb_seckill_voucher SET stock = stock + #{delta}, update_time = NOW() WHERE voucher_id = #{voucherId}")
    int restoreStock(@Param("voucherId") Long voucherId, @Param("delta") int delta);

    @Update("UPDATE tb_seckill_voucher SET stock = stock + #{delta}, init_stock = GREATEST(init_stock, stock + #{delta}), update_time = NOW() WHERE voucher_id = #{voucherId} AND stock + #{delta} >= 0")
    int adjustStockAtomically(@Param("voucherId") Long voucherId, @Param("delta") int delta);
}
