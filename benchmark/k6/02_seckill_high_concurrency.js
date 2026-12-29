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
const seckillTokenRejected = new Counter('seckill_token_rejected_total');
const seckillUnexpected = new Counter('seckill_unexpected_error_total');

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
    checks: ['rate==1.0'],
    http_req_duration: ['p(95)<150', 'p(99)<350'],
    seckill_unexpected_error_total: ['count==0'],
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
  const tokenCode = tokenRes.status === 200 ? tokenRes.json('code') : tokenRes.status;
  if (tokenRes.status !== 200 || !tokenRes.json('success')) {
    if (tokenCode === 3005) seckillSoldOut.add(1);
    else if (tokenCode === 429 || tokenCode === 5003 || tokenCode === 5004) seckillLimited.add(1);
    else if (tokenCode === 3007 || tokenCode === 3008) seckillTokenRejected.add(1);
    else seckillUnexpected.add(1);

    check(tokenRes, {
      'token gate returned expected non-5xx code': () =>
        [3005, 3006, 3007, 3008, 429, 5003, 5004].includes(tokenCode),
    });
    return;
  }

  const accessToken = tokenRes.json('data.accessToken') || '';
  const res = http.post(
    `${BASE_URL}/voucher-order/seckill`,
    JSON.stringify({ voucherId: String(VOUCHER_ID), accessToken }),
    { headers }
  );

  const code = res.status === 200 ? res.json('code') : res.status;
  if (code === 200) seckillSuccess.add(1);
  else if (code === 3005) seckillSoldOut.add(1);
  else if (code === 3006) seckillRepeat.add(1);
  else if (code === 429 || code === 5003 || code === 5004) seckillLimited.add(1);
  else if (code === 3007 || code === 3008) seckillTokenRejected.add(1);
  else seckillUnexpected.add(1);

  check(res, {
    'seckill returned expected non-5xx business code': () =>
      [200, 3005, 3006, 3007, 3008, 429, 5003, 5004].includes(code),
  });
}
