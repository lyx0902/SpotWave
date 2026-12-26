package com.spotwave.sharding.util;

/**
 * Deterministic shard route calculator aligned with SpotWave's ShardingSphere-JDBC topology.
 * <p>
 * Two physical databases: {@code wave_0}, {@code wave_1}; two table shards per logical table: {@code _0}, {@code _1}.
 */
public final class ShardingRouteCalculator {

    public static final int DB_SHARD_COUNT = 2;
    public static final int TABLE_SHARD_COUNT = 2;

    private ShardingRouteCalculator() {
    }

    /**
     * MOD 2 database routing for numeric keys (user.id, user_info.user_id, voucher.id, seckill_voucher.voucher_id, order.user_id).
     */
    public static int modDbIndex(long shardingKey) {
        return (int) Math.floorMod(shardingKey, DB_SHARD_COUNT);
    }

    /**
     * Inline {@code key.intdiv(2) % 2} table routing to avoid hot-shard correlation with MOD 2 database routing.
     */
    public static int intDivModTableIndex(long shardingKey) {
        long divided = Math.floorDiv(shardingKey, DB_SHARD_COUNT);
        return (int) Math.floorMod(divided, TABLE_SHARD_COUNT);
    }

    /**
     * MOD 2 table routing (e.g. tb_voucher_order by voucher_id).
     */
    public static int modTableIndex(long shardingKey) {
        return (int) Math.floorMod(shardingKey, TABLE_SHARD_COUNT);
    }

    /**
     * HASH_MOD 2 routing consistent with ShardingSphere's {@code HASH_MOD} algorithm (Math.abs(hashCode) % shardingCount).
     */
    public static int hashModIndex(Object shardingKey) {
        if (shardingKey == null) {
            return 0;
        }
        int hash = Math.abs(String.valueOf(shardingKey).hashCode());
        return hash % DB_SHARD_COUNT;
    }

    public static String dbName(int dbIndex) {
        return "wave_" + dbIndex;
    }

    public static String tableName(String logicTable, int tableIndex) {
        return logicTable + "_" + tableIndex;
    }

    public static String resolveOrderDbShard(long userId) {
        return dbName(modDbIndex(userId));
    }

    public static String resolveOrderTableShard(long voucherId) {
        return tableName("tb_voucher_order", modTableIndex(voucherId));
    }

    public static String resolveUserDbShard(long userId) {
        return dbName(modDbIndex(userId));
    }

    public static String resolveUserTableShard(long userId) {
        return tableName("tb_user", intDivModTableIndex(userId));
    }

    public static String resolveRouterDbShard(long orderId) {
        return dbName(hashModIndex(orderId));
    }

    public static String resolveRouterTableShard(long orderId) {
        return tableName("tb_voucher_order_router", hashModIndex(orderId));
    }
}
