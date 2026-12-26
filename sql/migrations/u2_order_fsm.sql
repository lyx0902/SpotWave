-- SpotWave U2 Migration: Order FSM status comment alignment & payment/close columns
-- Applies cleanly across wave_0 and wave_1 sharded tb_voucher_order_0 / tb_voucher_order_1

ALTER TABLE `wave_0`.`tb_voucher_order_0`
    MODIFY COLUMN `status` TINYINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '订单状态：1未支付 2已支付 3已取消 4超时自动关单 5已退款 6已核销',
    ADD COLUMN IF NOT EXISTS `pay_trade_no` VARCHAR(64) DEFAULT '' COMMENT '支付流水号' AFTER `reconciliation_status`,
    ADD COLUMN IF NOT EXISTS `close_time` DATETIME DEFAULT NULL COMMENT '关单时间' AFTER `refund_time`;

ALTER TABLE `wave_0`.`tb_voucher_order_1`
    MODIFY COLUMN `status` TINYINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '订单状态：1未支付 2已支付 3已取消 4超时自动关单 5已退款 6已核销',
    ADD COLUMN IF NOT EXISTS `pay_trade_no` VARCHAR(64) DEFAULT '' COMMENT '支付流水号' AFTER `reconciliation_status`,
    ADD COLUMN IF NOT EXISTS `close_time` DATETIME DEFAULT NULL COMMENT '关单时间' AFTER `refund_time`;

ALTER TABLE `wave_1`.`tb_voucher_order_0`
    MODIFY COLUMN `status` TINYINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '订单状态：1未支付 2已支付 3已取消 4超时自动关单 5已退款 6已核销',
    ADD COLUMN IF NOT EXISTS `pay_trade_no` VARCHAR(64) DEFAULT '' COMMENT '支付流水号' AFTER `reconciliation_status`,
    ADD COLUMN IF NOT EXISTS `close_time` DATETIME DEFAULT NULL COMMENT '关单时间' AFTER `refund_time`;

ALTER TABLE `wave_1`.`tb_voucher_order_1`
    MODIFY COLUMN `status` TINYINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '订单状态：1未支付 2已支付 3已取消 4超时自动关单 5已退款 6已核销',
    ADD COLUMN IF NOT EXISTS `pay_trade_no` VARCHAR(64) DEFAULT '' COMMENT '支付流水号' AFTER `reconciliation_status`,
    ADD COLUMN IF NOT EXISTS `close_time` DATETIME DEFAULT NULL COMMENT '关单时间' AFTER `refund_time`;
