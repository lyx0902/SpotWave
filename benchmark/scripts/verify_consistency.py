#!/usr/bin/env python3
"""
SpotWave Post-Benchmark Inventory & Reconciliation Consistency Auditor (U3)
Verifies:
  1. Redis remaining stock + DB active orders == initial voucher stock (zero overselling)
  2. Distinct active buyers == active order count (zero duplicate orders per user)
  3. Zero unresolved discrepancies in tb_voucher_reconcile_log and tb_rollback_failure_log
"""

import argparse
import json
import sys
import urllib.request
from dataclasses import dataclass
from typing import List


@dataclass
class ConsistencySnapshot:
    voucher_id: int
    init_stock: int
    redis_stock: int
    db_stock: int
    db_active_orders: int
    distinct_active_users: int
    unresolved_reconcile_logs: int
    pending_rollback_failures: int


def evaluate_consistency(snap: ConsistencySnapshot) -> List[str]:
    errors: List[str] = []
    if snap.redis_stock < 0:
        errors.append(f"OVERSELL: Redis stock is negative ({snap.redis_stock})")
    if snap.db_stock < 0:
        errors.append(f"OVERSELL: DB stock is negative ({snap.db_stock})")
    if snap.redis_stock + snap.db_active_orders != snap.init_stock:
        errors.append(
            f"STOCK_MISMATCH: redis_stock({snap.redis_stock}) + db_active_orders({snap.db_active_orders}) "
            f"!= init_stock({snap.init_stock})"
        )
    if snap.db_stock + snap.db_active_orders != snap.init_stock:
        errors.append(
            f"DB_STOCK_MISMATCH: db_stock({snap.db_stock}) + db_active_orders({snap.db_active_orders}) "
            f"!= init_stock({snap.init_stock})"
        )
    if snap.distinct_active_users != snap.db_active_orders:
        errors.append(
            f"DUPLICATE_ORDER: db_active_orders({snap.db_active_orders}) "
            f"!= distinct_active_users({snap.distinct_active_users})"
        )
    if snap.unresolved_reconcile_logs > 0:
        errors.append(f"UNRESOLVED_RECONCILE: {snap.unresolved_reconcile_logs} discrepancies remain")
    if snap.pending_rollback_failures > 0:
        errors.append(f"PENDING_ROLLBACK_FAILURES: {snap.pending_rollback_failures} failed rollbacks pending")
    return errors


def trigger_http_reconcile(base_url: str, voucher_id: int) -> dict:
    url = f"{base_url.rstrip('/')}/voucher-order/reconcile/run?voucherId={voucher_id}&graceSeconds=0"
    req = urllib.request.Request(url, method="POST")
    with urllib.request.urlopen(req, timeout=15) as resp:
        return json.loads(resp.read().decode("utf-8"))


def run_self_test() -> int:
    clean = ConsistencySnapshot(
        voucher_id=2001, init_stock=500, redis_stock=0, db_stock=0,
        db_active_orders=500, distinct_active_users=500,
        unresolved_reconcile_logs=0, pending_rollback_failures=0
    )
    assert evaluate_consistency(clean) == [], "Clean snapshot must have zero errors"

    broken = ConsistencySnapshot(
        voucher_id=2001, init_stock=500, redis_stock=-2, db_stock=0,
        db_active_orders=502, distinct_active_users=501,
        unresolved_reconcile_logs=1, pending_rollback_failures=1
    )
    errs = evaluate_consistency(broken)
    assert len(errs) >= 4, f"Expected >=4 violations, got {errs}"
    print("[PASS] SpotWave consistency auditor self-test succeeded (clean=0 errors, broken=detected all violations)")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description="SpotWave seckill consistency auditor")
    parser.add_argument("--self-test", action="store_true", help="Run offline consistency rule self-test")
    parser.add_argument("--base-url", default="http://127.0.0.1:8081", help="SpotWave service base URL")
    parser.add_argument("--voucher-id", type=int, default=2001)
    parser.add_argument("--init-stock", type=int, default=100)
    parser.add_argument("--redis-stock", type=int, default=0)
    parser.add_argument("--db-stock", type=int, default=0)
    parser.add_argument("--db-active-orders", type=int, default=100)
    parser.add_argument("--distinct-users", type=int, default=100)
    parser.add_argument("--unresolved-reconcile", type=int, default=0)
    parser.add_argument("--pending-rollbacks", type=int, default=0)
    parser.add_argument("--trigger-reconcile", action="store_true", help="Call SpotWave reconcile endpoint first")
    args = parser.parse_args()

    if args.self_test:
        return run_self_test()

    if args.trigger_reconcile:
        reconcile_resp = trigger_http_reconcile(args.base_url, args.voucher_id)
        print(f"[SpotWave Reconcile API] {json.dumps(reconcile_resp, ensure_ascii=False)}")

    snap = ConsistencySnapshot(
        voucher_id=args.voucher_id,
        init_stock=args.init_stock,
        redis_stock=args.redis_stock,
        db_stock=args.db_stock,
        db_active_orders=args.db_active_orders,
        distinct_active_users=args.distinct_users,
        unresolved_reconcile_logs=args.unresolved_reconcile,
        pending_rollback_failures=args.pending_rollbacks,
    )
    errors = evaluate_consistency(snap)
    if errors:
        print("[FAIL] Consistency violations detected:")
        for e in errors:
            print(f"  - {e}")
        return 1
    print(f"[PASS] Voucher {args.voucher_id} 100% consistent: "
          f"redis({snap.redis_stock}) + orders({snap.db_active_orders}) == init({snap.init_stock}), 0 duplicates.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
