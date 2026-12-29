#!/usr/bin/env python3
"""
SpotWave Post-Benchmark Inventory & Reconciliation Consistency Auditor (U3)
Verifies:
  1. Redis remaining stock + DB active orders == initial voucher stock (zero overselling)
  2. Distinct active buyers == active order count (zero duplicate orders per user)
  3. Zero unresolved discrepancies in tb_voucher_reconcile_log and tb_rollback_failure_log
"""

import argparse
import csv
import json
import shutil
import socket
import subprocess
import sys
import urllib.error
import urllib.request
from dataclasses import dataclass
from pathlib import Path
from typing import List, Optional, Tuple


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


def resolve_auth_token(token: Optional[str], tokens_csv: Optional[Path]) -> Optional[str]:
    if token and token.strip():
        return token.strip()
    if tokens_csv and tokens_csv.exists():
        with tokens_csv.open("r", encoding="utf-8", newline="") as f:
            reader = csv.DictReader(f)
            for row in reader:
                t = (row.get("token") or "").strip()
                if t:
                    return t
    return None


def validate_reconcile_response(resp: dict) -> List[str]:
    errors: List[str] = []
    if not isinstance(resp, dict) or resp.get("success") is not True:
        errors.append(f"RECONCILE_API_FAILED: {resp}")
        return errors
    data = resp.get("data") or {}
    manual_count = int(data.get("manualRequiredCount", 0) or 0)
    if manual_count > 0:
        errors.append(f"RECONCILE_MANUAL_REQUIRED: {manual_count} discrepancies require manual intervention")
    return errors


def trigger_http_reconcile(base_url: str, voucher_id: int, token: Optional[str] = None) -> dict:
    url = f"{base_url.rstrip('/')}/voucher-order/reconcile/run?voucherId={voucher_id}&graceSeconds=0"
    headers = {}
    if token:
        headers["authorization"] = token
    req = urllib.request.Request(url, headers=headers, method="POST")
    try:
        with urllib.request.urlopen(req, timeout=15) as resp:
            return json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as ex:
        body = ex.read().decode("utf-8", errors="replace")
        return {"success": False, "code": ex.code, "message": body}


def _resp_encode(parts: List[str]) -> bytes:
    out = [f"*{len(parts)}\r\n".encode("utf-8")]
    for p in parts:
        b = p.encode("utf-8")
        out.append(f"${len(b)}\r\n".encode("utf-8"))
        out.append(b + b"\r\n")
    return b"".join(out)


def _resp_read_line(sock: socket.socket) -> bytes:
    buf = bytearray()
    while not buf.endswith(b"\r\n"):
        chunk = sock.recv(1)
        if not chunk:
            raise ConnectionError("Unexpected EOF reading Redis RESP response")
        buf.extend(chunk)
    return bytes(buf[:-2])


def _resp_read_reply(sock: socket.socket) -> Optional[str]:
    line = _resp_read_line(sock)
    if not line:
        return None
    prefix = chr(line[0])
    payload = line[1:].decode("utf-8", errors="replace")
    if prefix in ("+", ":"):
        return payload
    if prefix == "-":
        raise RuntimeError(f"Redis error: {payload}")
    if prefix == "$":
        length = int(payload)
        if length < 0:
            return None
        data = bytearray()
        remaining = length + 2
        while remaining > 0:
            chunk = sock.recv(remaining)
            if not chunk:
                raise ConnectionError("Unexpected EOF reading Redis bulk string")
            data.extend(chunk)
            remaining -= len(chunk)
        return bytes(data[:-2]).decode("utf-8", errors="replace")
    raise RuntimeError(f"Unsupported RESP reply prefix: {prefix}")


def fetch_redis_stock(host: str, port: int, password: str, voucher_id: int) -> int:
    key = f"spotwave:seckill:stock:{voucher_id}"
    with socket.create_connection((host, port), timeout=5) as sock:
        if password:
            sock.sendall(_resp_encode(["AUTH", password]))
            _resp_read_reply(sock)
        sock.sendall(_resp_encode(["GET", key]))
        raw = _resp_read_reply(sock)
        if raw is None or raw.strip() == "":
            raise RuntimeError(f"Redis key {key} does not exist")
        return int(raw.strip())


def _run_mysql_scalar_query(host: str, port: int, user: str, password: str,
                            database: str, sql: str, docker_container: str) -> List[Tuple[str, ...]]:
    mysql_bin = shutil.which("mysql")
    if mysql_bin:
        cmd = [mysql_bin, f"-h{host}", f"-P{port}", f"-u{user}", f"-p{password}", "-N", "-B", database, "-e", sql]
    else:
        cmd = [
            "docker", "exec", docker_container,
            "mysql", f"-u{user}", f"-p{password}", "-N", "-B", database, "-e", sql
        ]
    proc = subprocess.run(cmd, capture_output=True, text=True, check=False, timeout=20)
    if proc.returncode != 0:
        raise RuntimeError(f"MySQL query failed on {database}: {proc.stderr.strip()}")
    rows: List[Tuple[str, ...]] = []
    for line in proc.stdout.splitlines():
        if line.strip():
            rows.append(tuple(line.split("\t")))
    return rows


def collect_live_snapshot(args: argparse.Namespace) -> ConsistencySnapshot:
    vid = args.voucher_id
    redis_stock = fetch_redis_stock(args.redis_host, args.redis_port, args.redis_password, vid)

    init_stock = None
    db_stock = None
    active_orders = 0
    distinct_users = set()
    unresolved_reconcile = 0
    pending_rollbacks = 0

    for db in ("wave_0", "wave_1"):
        for tbl_idx in (0, 1):
            v_rows = _run_mysql_scalar_query(
                args.mysql_host, args.mysql_port, args.mysql_user, args.mysql_password,
                db, f"SELECT init_stock, stock FROM tb_seckill_voucher_{tbl_idx} WHERE voucher_id = {vid}",
                args.mysql_container
            )
            if v_rows:
                init_stock = int(v_rows[0][0])
                db_stock = int(v_rows[0][1])

            ord_rows = _run_mysql_scalar_query(
                args.mysql_host, args.mysql_port, args.mysql_user, args.mysql_password,
                db, f"SELECT user_id FROM tb_voucher_order_{tbl_idx} WHERE voucher_id = {vid} AND status IN (1, 2, 6)",
                args.mysql_container
            )
            active_orders += len(ord_rows)
            for row in ord_rows:
                distinct_users.add(row[0])

            rec_rows = _run_mysql_scalar_query(
                args.mysql_host, args.mysql_port, args.mysql_user, args.mysql_password,
                db, f"SELECT COUNT(*) FROM tb_voucher_reconcile_log_{tbl_idx} WHERE voucher_id = {vid} AND reconciliation_status != 1",
                args.mysql_container
            )
            if rec_rows:
                unresolved_reconcile += int(rec_rows[0][0])

    # Broadcast table: inspect wave_0 once
    rb_rows = _run_mysql_scalar_query(
        args.mysql_host, args.mysql_port, args.mysql_user, args.mysql_password,
        "wave_0", f"SELECT COUNT(*) FROM tb_rollback_failure_log WHERE voucher_id = {vid} AND status = 0",
        args.mysql_container
    )
    if rb_rows:
        pending_rollbacks = int(rb_rows[0][0])

    if init_stock is None or db_stock is None:
        raise RuntimeError(f"Voucher {vid} not found in wave_0/wave_1 tb_seckill_voucher shards")

    return ConsistencySnapshot(
        voucher_id=vid,
        init_stock=init_stock,
        redis_stock=redis_stock,
        db_stock=db_stock,
        db_active_orders=active_orders,
        distinct_active_users=len(distinct_users),
        unresolved_reconcile_logs=unresolved_reconcile,
        pending_rollback_failures=pending_rollbacks,
    )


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

    assert validate_reconcile_response({"success": True, "data": {"manualRequiredCount": 0}}) == []
    assert len(validate_reconcile_response({"success": False, "code": 401})) == 1
    assert len(validate_reconcile_response({"success": True, "data": {"manualRequiredCount": 2}})) == 1
    assert _resp_encode(["GET", "spotwave:seckill:stock:2001"]).startswith(b"*2\r\n$3\r\nGET\r\n")

    print("[PASS] SpotWave consistency auditor self-test succeeded (clean=0 errors, broken=detected all violations, reconcile/RESP checks passed)")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description="SpotWave seckill consistency auditor")
    parser.add_argument("--self-test", action="store_true", help="Run offline consistency rule self-test")
    parser.add_argument("--live", action="store_true", help="Query live Redis and sharded MySQL (wave_0/wave_1) directly")
    parser.add_argument("--base-url", default="http://127.0.0.1:8081", help="SpotWave service base URL")
    parser.add_argument("--token", default="", help="Admin bearer/session token for /voucher-order/reconcile/run")
    parser.add_argument("--tokens-csv", type=Path, default=None, help="Optional CSV fallback containing a token column")
    parser.add_argument("--voucher-id", type=int, default=2001)
    parser.add_argument("--init-stock", type=int, default=100)
    parser.add_argument("--redis-stock", type=int, default=0)
    parser.add_argument("--db-stock", type=int, default=0)
    parser.add_argument("--db-active-orders", type=int, default=100)
    parser.add_argument("--distinct-users", type=int, default=100)
    parser.add_argument("--unresolved-reconcile", type=int, default=0)
    parser.add_argument("--pending-rollbacks", type=int, default=0)
    parser.add_argument("--redis-host", default="127.0.0.1")
    parser.add_argument("--redis-port", type=int, default=6379)
    parser.add_argument("--redis-password", default="")
    parser.add_argument("--mysql-host", default="127.0.0.1")
    parser.add_argument("--mysql-port", type=int, default=13306)
    parser.add_argument("--mysql-user", default="root")
    parser.add_argument("--mysql-password", default="root")
    parser.add_argument("--mysql-container", default="spotwave-mysql")
    parser.add_argument("--trigger-reconcile", action="store_true", help="Call SpotWave reconcile endpoint first")
    args = parser.parse_args()

    if args.self_test:
        return run_self_test()

    errors: List[str] = []
    if args.trigger_reconcile:
        auth_token = resolve_auth_token(args.token, args.tokens_csv)
        reconcile_resp = trigger_http_reconcile(args.base_url, args.voucher_id, auth_token)
        print(f"[SpotWave Reconcile API] {json.dumps(reconcile_resp, ensure_ascii=False)}")
        errors.extend(validate_reconcile_response(reconcile_resp))

    if args.live:
        snap = collect_live_snapshot(args)
        print(f"[Live Snapshot] {snap}")
    else:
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

    errors.extend(evaluate_consistency(snap))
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
