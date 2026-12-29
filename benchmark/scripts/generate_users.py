#!/usr/bin/env python3
"""
SpotWave Benchmark User & Token Generator (U3)
Generates 5,000+ sharded SQL user records, Redis RESP token preload commands,
and benchmark/data/users_tokens.csv for k6 & JMeter high-concurrency suites.
"""

import argparse
import csv
import hashlib
import json
from pathlib import Path


def java_string_hashcode(s: str) -> int:
    h = 0
    for ch in s:
        h = (31 * h + ord(ch)) & 0xFFFFFFFF
    if h >= 0x80000000:
        h -= 0x100000000
    return h


def hash_mod_2(key: str) -> int:
    return abs(java_string_hashcode(key)) % 2


def resp_set_ex(key: str, ttl_sec: int, value: str) -> str:
    parts = ["SET", key, value, "EX", str(ttl_sec)]
    lines = [f"*{len(parts)}"]
    for p in parts:
        b = p.encode("utf-8")
        lines.append(f"${len(b)}")
        lines.append(p)
    return "\r\n".join(lines) + "\r\n"


def generate(count: int, start_id: int, out_dir: Path, ttl_seconds: int) -> None:
    if count <= 0:
        raise ValueError(f"count must be > 0, got {count}")
    if start_id < 0 or start_id + count > 100_000_000:
        raise ValueError(
            f"start_id({start_id}) + count({count}) must stay within [0, 100000000] to avoid 11-digit phone collisions"
        )
    out_dir.mkdir(parents=True, exist_ok=True)
    csv_path = out_dir / "users_tokens.csv"
    sql0_path = out_dir / "seed_users_wave_0.sql"
    sql1_path = out_dir / "seed_users_wave_1.sql"
    redis_path = out_dir / "seed_redis_tokens.resp"

    sql_lines = {
        0: ["SET NAMES utf8mb4;\nUSE `wave_0`;\nSET autocommit=0;\n"],
        1: ["SET NAMES utf8mb4;\nUSE `wave_1`;\nSET autocommit=0;\n"],
    }
    pwd_md5 = hashlib.md5(b"123456").hexdigest()

    with csv_path.open("w", newline="", encoding="utf-8") as csv_file, \
         redis_path.open("w", encoding="utf-8", newline="") as resp_file:
        writer = csv.writer(csv_file)
        writer.writerow(["userId", "phone", "token", "level"])

        for idx in range(count):
            uid = start_id + idx
            phone = f"139{uid:08d}"[-11:]
            nick = f"wave_bench_{uid}"
            level = idx % 10
            token = hashlib.sha256(f"spotwave-bench-{uid}-{phone}".encode("utf-8")).hexdigest()[:32]
            icon = f"https://api.dicebear.com/9.x/thumbs/svg?seed=bench{uid}"

            db_idx = uid % 2
            tbl_idx = (uid // 2) % 2
            sql_lines[db_idx].append(
                f"INSERT IGNORE INTO `tb_user_{tbl_idx}` (`id`,`phone`,`password`,`nick_name`,`icon`) "
                f"VALUES ({uid},'{phone}','{pwd_md5}','{nick}','{icon}');\n"
            )
            sql_lines[db_idx].append(
                f"INSERT IGNORE INTO `tb_user_info_{tbl_idx}` (`user_id`,`city`,`introduce`,`credits`,`level`) "
                f"VALUES ({uid},'上海','SpotWave压测用户',{level * 1000},{level});\n"
            )

            phone_shard = hash_mod_2(phone)
            sql_lines[phone_shard].append(
                f"INSERT IGNORE INTO `tb_user_phone_{phone_shard}` (`id`,`phone`,`user_id`) "
                f"VALUES ({uid + 10000000},'{phone}',{uid});\n"
            )

            session_json = json.dumps(
                {"id": uid, "nickName": nick, "icon": icon, "level": level, "role": "USER"},
                ensure_ascii=False,
                separators=(",", ":")
            )
            resp_file.write(resp_set_ex(f"spotwave:login:token:{token}", ttl_seconds, session_json))
            writer.writerow([uid, phone, token, level])

    for db_idx, target in ((0, sql0_path), (1, sql1_path)):
        sql_lines[db_idx].append("COMMIT;\n")
        target.write_text("".join(sql_lines[db_idx]), encoding="utf-8")

    print(f"[SpotWave Bench] Generated {count} users & tokens:")
    print(f"  - CSV:        {csv_path}")
    print(f"  - MySQL DB0:  {sql0_path}")
    print(f"  - MySQL DB1:  {sql1_path}")
    print(f"  - Redis RESP: {redis_path} (load via: cat {redis_path} | redis-cli --pipe)")


def main() -> None:
    parser = argparse.ArgumentParser(description="Generate SpotWave benchmark users and Redis tokens")
    parser.add_argument("--count", type=int, default=5000, help="Number of users to generate (default: 5000)")
    parser.add_argument("--start-id", type=int, default=100000, help="Starting user ID")
    parser.add_argument("--ttl", type=int, default=7200, help="Redis session token TTL in seconds")
    parser.add_argument("--out", "--out-dir", dest="out", type=Path, default=Path(__file__).resolve().parents[1] / "data")
    args = parser.parse_args()
    generate(args.count, args.start_id, args.out, args.ttl)


if __name__ == "__main__":
    main()
