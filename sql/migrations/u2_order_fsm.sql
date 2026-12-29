-- SpotWave U2 Migration: Oracle MySQL 8.0 compatible idempotent DDL
-- Applies cleanly across wave_0 and wave_1 sharded tb_voucher_order_0 / tb_voucher_order_1

DELIMITER $$

DROP PROCEDURE IF EXISTS `wave_0`.`sp_spotwave_u2_order_fsm_migrate` $$
CREATE PROCEDURE `wave_0`.`sp_spotwave_u2_order_fsm_migrate`(
    IN p_schema VARCHAR(64),
    IN p_table  VARCHAR(64)
)
BEGIN
    SET @sql_mod = CONCAT(
        'ALTER TABLE `', p_schema, '`.`', p_table,
        '` MODIFY COLUMN `status` TINYINT UNSIGNED NOT NULL DEFAULT 1 COMMENT ''订单状态：1未支付 2已支付 3已取消 4超时自动关单 5已退款 6已核销'''
    );
    PREPARE stmt_mod FROM @sql_mod;
    EXECUTE stmt_mod;
    DEALLOCATE PREPARE stmt_mod;

    IF NOT EXISTS (
        SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS
        WHERE TABLE_SCHEMA = p_schema AND TABLE_NAME = p_table AND COLUMN_NAME = 'pay_trade_no'
    ) THEN
        SET @sql_trade = CONCAT(
            'ALTER TABLE `', p_schema, '`.`', p_table,
            '` ADD COLUMN `pay_trade_no` VARCHAR(64) DEFAULT '''' COMMENT ''支付流水号'' AFTER `reconciliation_status`'
        );
        PREPARE stmt_trade FROM @sql_trade;
        EXECUTE stmt_trade;
        DEALLOCATE PREPARE stmt_trade;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS
        WHERE TABLE_SCHEMA = p_schema AND TABLE_NAME = p_table AND COLUMN_NAME = 'close_time'
    ) THEN
        SET @sql_close = CONCAT(
            'ALTER TABLE `', p_schema, '`.`', p_table,
            '` ADD COLUMN `close_time` DATETIME DEFAULT NULL COMMENT ''关单时间'' AFTER `refund_time`'
        );
        PREPARE stmt_close FROM @sql_close;
        EXECUTE stmt_close;
        DEALLOCATE PREPARE stmt_close;
    END IF;
END $$

DELIMITER ;

CALL `wave_0`.`sp_spotwave_u2_order_fsm_migrate`('wave_0', 'tb_voucher_order_0');
CALL `wave_0`.`sp_spotwave_u2_order_fsm_migrate`('wave_0', 'tb_voucher_order_1');
CALL `wave_0`.`sp_spotwave_u2_order_fsm_migrate`('wave_1', 'tb_voucher_order_0');
CALL `wave_0`.`sp_spotwave_u2_order_fsm_migrate`('wave_1', 'tb_voucher_order_1');

DROP PROCEDURE IF EXISTS `wave_0`.`sp_spotwave_u2_order_fsm_migrate`;
