package com.spotwave.core.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.spotwave.common.enums.BusinessType;
import com.spotwave.common.enums.LogType;
import com.spotwave.common.enums.ReconciliationStatus;
import com.spotwave.core.entity.VoucherReconcileLog;
import com.spotwave.core.mapper.VoucherReconcileLogMapper;
import com.spotwave.idgen.core.SnowflakeIdGenerator;
import com.spotwave.parameter.dto.ReconcileLogQueryDto;
import com.spotwave.parameter.vo.ReconcileLogVo;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Sharded inventory reconciliation audit log service.
 */
@Service
@RequiredArgsConstructor
public class VoucherReconcileLogService extends ServiceImpl<VoucherReconcileLogMapper, VoucherReconcileLog> {

    private final SnowflakeIdGenerator snowflakeIdGenerator;

    public VoucherReconcileLog recordLog(Long orderId,
                                         Long userId,
                                         Long voucherId,
                                         String messageId,
                                         Integer beforeQty,
                                         Integer changeQty,
                                         Integer afterQty,
                                         String traceId,
                                         LogType logType,
                                         BusinessType businessType,
                                         ReconciliationStatus status,
                                         String remark) {
        VoucherReconcileLog entry = VoucherReconcileLog.builder()
                .id(snowflakeIdGenerator.nextId())
                .orderId(orderId)
                .userId(userId)
                .voucherId(voucherId)
                .messageId(messageId == null ? "" : messageId)
                .beforeQty(beforeQty == null ? 0 : beforeQty)
                .changeQty(changeQty == null ? 0 : changeQty)
                .afterQty(afterQty == null ? 0 : afterQty)
                .traceId(traceId == null ? "" : traceId)
                .logType(logType.getCode())
                .businessType(businessType.getCode())
                .reconciliationStatus(status.getCode())
                .remark(remark == null ? "" : remark)
                .createTime(LocalDateTime.now())
                .updateTime(LocalDateTime.now())
                .build();
        save(entry);
        return entry;
    }

    public List<ReconcileLogVo> queryLogs(ReconcileLogQueryDto query) {
        int pageNum = (query.getPageNum() == null || query.getPageNum() < 1) ? 1 : query.getPageNum();
        int pageSize = (query.getPageSize() == null || query.getPageSize() < 1) ? 20 : Math.min(query.getPageSize(), 100);
        Page<VoucherReconcileLog> page = lambdaQuery()
                .eq(query.getOrderId() != null, VoucherReconcileLog::getOrderId, query.getOrderId())
                .eq(query.getUserId() != null, VoucherReconcileLog::getUserId, query.getUserId())
                .eq(query.getVoucherId() != null, VoucherReconcileLog::getVoucherId, query.getVoucherId())
                .eq(query.getTraceId() != null && !query.getTraceId().isBlank(), VoucherReconcileLog::getTraceId, query.getTraceId())
                .eq(query.getLogType() != null, VoucherReconcileLog::getLogType, query.getLogType())
                .eq(query.getBusinessType() != null, VoucherReconcileLog::getBusinessType, query.getBusinessType())
                .eq(query.getReconciliationStatus() != null, VoucherReconcileLog::getReconciliationStatus, query.getReconciliationStatus())
                .ge(query.getStartTime() != null, VoucherReconcileLog::getCreateTime, query.getStartTime())
                .le(query.getEndTime() != null, VoucherReconcileLog::getCreateTime, query.getEndTime())
                .orderByDesc(VoucherReconcileLog::getCreateTime)
                .page(new Page<>(pageNum, pageSize));
        return page.getRecords().stream().map(this::toVo).toList();
    }

    public boolean markOrderReconciled(Long orderId, ReconciliationStatus targetStatus) {
        return lambdaUpdate()
                .set(VoucherReconcileLog::getReconciliationStatus, targetStatus.getCode())
                .set(VoucherReconcileLog::getUpdateTime, LocalDateTime.now())
                .eq(VoucherReconcileLog::getOrderId, orderId)
                .update();
    }

    public ReconcileLogVo toVo(VoucherReconcileLog log) {
        LogType lt = LogType.fromCode(log.getLogType());
        BusinessType bt = BusinessType.fromCode(log.getBusinessType());
        ReconciliationStatus rs = ReconciliationStatus.fromCode(log.getReconciliationStatus());
        return ReconcileLogVo.builder()
                .id(log.getId())
                .orderId(log.getOrderId())
                .userId(log.getUserId())
                .voucherId(log.getVoucherId())
                .messageId(log.getMessageId())
                .beforeQty(log.getBeforeQty())
                .changeQty(log.getChangeQty())
                .afterQty(log.getAfterQty())
                .traceId(log.getTraceId())
                .logType(log.getLogType())
                .logTypeDesc(lt == null ? "" : lt.getDesc())
                .businessType(log.getBusinessType())
                .businessTypeDesc(bt == null ? "" : bt.getDesc())
                .reconciliationStatus(log.getReconciliationStatus())
                .reconciliationStatusDesc(rs == null ? "" : rs.getDesc())
                .remark(log.getRemark())
                .createTime(log.getCreateTime())
                .build();
    }
}
