import http from 'k6/http';
import { check } from 'k6';
import { Counter } from 'k6/metrics';

// Scenario 4: Multi-Dimensional Rate Limit & Progressive Penalty Protection

const BASE_URL = __ENV.BASE_URL || 'http://127.0.0.1:8081';
const allowedCounter = new Counter('ratelimit_allowed_total');
const blockedCounter = new Counter('ratelimit_blocked_total');

export const options = {
  scenarios: {
    rate_limit_spike: {
      executor: 'constant-vus',
      vus: 20,
      duration: '15s',
    },
  },
  thresholds: {
    checks: ['rate==1.0'],
    ratelimit_blocked_total: ['count>0'],
  },
};

export default function () {
  const res = http.get(`${BASE_URL}/test/rate-limit-probe`);
  const code = res.status === 200 ? res.json('code') : res.status;
  if (code === 200) {
    allowedCounter.add(1);
  } else {
    blockedCounter.add(1);
  }
  check(res, {
    'valid allow or rate-limit block': () => code === 200 || code === 429 || code === 5003 || code === 5004,
  });
}
