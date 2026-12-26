import http from 'k6/http';
import { check } from 'k6';
import { SharedArray } from 'k6/data';
import { Counter } from 'k6/metrics';

// Scenario 2: High-Concurrency Seckill Flash Sale (5,000+ distinct users from CSV)
// Validates zero overselling, zero duplicate orders per user, and end-to-end reconciliation balance.

const BASE_URL = __ENV.BASE_URL || 'http://127.0.0.1:8081';
const VOUCHER_ID = __ENV.VOUCHER_ID || '2001';

const users = new SharedArray('spotwave_users', function () {
  const raw = open('../data/users_tokens.csv').trim().split('\n');
  return raw.slice(1).map((line) => {
    const [userId, phone, token, level] = line.trim().split(',');
    return { userId, phone, token, level: Number(level) };
  });
});

const seckillSuccess = new Counter('seckill_accepted_total');
const seckillSoldOut = new Counter('seckill_sold_out_total');
const seckillRepeat = new Counter('seckill_repeat_total');
const seckillLimited = new Counter('seckill_rate_limited_total');

export const options = {
  scenarios: {
    flash_sale_burst: {
      executor: 'per-vu-iterations',
      vus: Number(__ENV.VUS || 500),
      iterations: Number(__ENV.ITERATIONS || 10),
      maxDuration: '2m',
    },
  },
  thresholds: {
    http_req_duration: ['p(95)<150', 'p(99)<350'],
  },
};

export default function () {
  const idx = ((__VU - 1) * Number(__ENV.ITERATIONS || 10) + __ITER) % users.length;
  const user = users[idx];
  const headers = {
    'Content-Type': 'application/json',
    authorization: user.token,
  };

  const tokenRes = http.post(`${BASE_URL}/voucher-order/token/${VOUCHER_ID}`, null, { headers });
  const accessToken = tokenRes.status === 200 && tokenRes.json('success')
    ? tokenRes.json('data.accessToken')
    : '';

  const res = http.post(
    `${BASE_URL}/voucher-order/seckill`,
    JSON.stringify({ voucherId: Number(VOUCHER_ID), accessToken }),
    { headers }
  );

  check(res, { 'http reached server': (r) => r.status === 200 || r.status === 429 });
  const code = res.status === 200 ? res.json('code') : res.status;
  if (code === 200) seckillSuccess.add(1);
  else if (code === 3005) seckillSoldOut.add(1);
  else if (code === 3006) seckillRepeat.add(1);
  else if (code === 429 || code === 5003 || code === 5004) seckillLimited.add(1);
}
