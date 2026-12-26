package com.spotwave.core.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.spotwave.core.entity.VoucherOrder;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

@Mapper
public interface VoucherOrderMapper extends BaseMapper<VoucherOrder> {

    /**
     * CAS state transition for payment settlement: UNPAID(1) -> PAID(2).
     */
    @Update("UPDATE tb_voucher_order SET status = #{targetStatus}, pay_type = #{payType}, " +
            "pay_trade_no = #{payTradeNo}, pay_time = #{payTime}, update_time = NOW() " +
            "WHERE id = #{orderId} AND user_id = #{userId} AND voucher_id = #{voucherId} AND status = #{expectedStatus}")
    int casPayOrder(@Param("orderId") Long orderId,
                    @Param("userId") Long userId,
                    @Param("voucherId") Long voucherId,
                    @Param("expectedStatus") Integer expectedStatus,
                    @Param("targetStatus") Integer targetStatus,
                    @Param("payType") Integer payType,
                    @Param("payTradeNo") String payTradeNo,
                    @Param("payTime") LocalDateTime payTime);

    /**
     * CAS state transition for user cancel or 15-minute timeout closure.
     */
    @Update("UPDATE tb_voucher_order SET status = #{targetStatus}, close_time = #{closeTime}, update_time = NOW() " +
            "WHERE id = #{orderId} AND user_id = #{userId} AND voucher_id = #{voucherId} AND status = #{expectedStatus}")
    int casCloseOrder(@Param("orderId") Long orderId,
                      @Param("userId") Long userId,
                      @Param("voucherId") Long voucherId,
                      @Param("expectedStatus") Integer expectedStatus,
                      @Param("targetStatus") Integer targetStatus,
                      @Param("closeTime") LocalDateTime closeTime);

    /**
     * CAS state transition for refunding a PAID order: PAID(2) -> REFUNDED(5).
     */
    @Update("UPDATE tb_voucher_order SET status = #{targetStatus}, refund_time = #{refundTime}, update_time = NOW() " +
            "WHERE id = #{orderId} AND user_id = #{userId} AND voucher_id = #{voucherId} AND status = #{expectedStatus}")
    int casRefundOrder(@Param("orderId") Long orderId,
                       @Param("userId") Long userId,
                       @Param("voucherId") Long voucherId,
                       @Param("expectedStatus") Integer expectedStatus,
                       @Param("targetStatus") Integer targetStatus,
                       @Param("refundTime") LocalDateTime refundTime);
}
