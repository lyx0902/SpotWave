-- MySQL 8. Stop order writes and back up both databases before migration.
-- Run the SELECT first. Resolve any rows it returns before applying DDL.
-- Each ALTER is atomic per shard. On retry skip shards with active_guard.
SELECT user_id, voucher_id, COUNT(*) AS active_orders
FROM (
    SELECT user_id, voucher_id FROM wave_0.tb_voucher_order_0 WHERE status IN (1, 2, 6)
    UNION ALL
    SELECT user_id, voucher_id FROM wave_0.tb_voucher_order_1 WHERE status IN (1, 2, 6)
    UNION ALL
    SELECT user_id, voucher_id FROM wave_1.tb_voucher_order_0 WHERE status IN (1, 2, 6)
    UNION ALL
    SELECT user_id, voucher_id FROM wave_1.tb_voucher_order_1 WHERE status IN (1, 2, 6)
) AS active
GROUP BY user_id, voucher_id HAVING COUNT(*) > 1;

ALTER TABLE wave_0.tb_voucher_order_0
    DROP INDEX `uk_order_user_voucher_0`,
    ADD COLUMN `active_guard` TINYINT GENERATED ALWAYS AS (CASE WHEN `status` IN (1, 2, 6) THEN 1 ELSE NULL END) VIRTUAL,
    ADD UNIQUE KEY `uk_order_user_voucher_0` (`user_id`, `voucher_id`, `active_guard`);

ALTER TABLE wave_0.tb_voucher_order_1
    DROP INDEX `uk_order_user_voucher_0`,
    ADD COLUMN `active_guard` TINYINT GENERATED ALWAYS AS (CASE WHEN `status` IN (1, 2, 6) THEN 1 ELSE NULL END) VIRTUAL,
    ADD UNIQUE KEY `uk_order_user_voucher_0` (`user_id`, `voucher_id`, `active_guard`);

ALTER TABLE wave_1.tb_voucher_order_0
    DROP INDEX `uk_order_user_voucher_0`,
    ADD COLUMN `active_guard` TINYINT GENERATED ALWAYS AS (CASE WHEN `status` IN (1, 2, 6) THEN 1 ELSE NULL END) VIRTUAL,
    ADD UNIQUE KEY `uk_order_user_voucher_0` (`user_id`, `voucher_id`, `active_guard`);

ALTER TABLE wave_1.tb_voucher_order_1
    DROP INDEX `uk_order_user_voucher_0`,
    ADD COLUMN `active_guard` TINYINT GENERATED ALWAYS AS (CASE WHEN `status` IN (1, 2, 6) THEN 1 ELSE NULL END) VIRTUAL,
    ADD UNIQUE KEY `uk_order_user_voucher_0` (`user_id`, `voucher_id`, `active_guard`);
