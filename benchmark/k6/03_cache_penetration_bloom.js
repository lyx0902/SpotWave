import http from 'k6/http';
import { check } from 'k6';
import { Counter } from 'k6/metrics';

// Scenario 3: Cache Penetration Attack against Shop Detail (BloomFilter Rejection Rate)

const BASE_URL = __ENV.BASE_URL || 'http://127.0.0.1:8081';
const bloomRejected = new Counter('bloom_rejected_total');

export const options = {
  scenarios: {
    penetration_flood: {
      executor: 'constant-arrival-rate',
      rate: Number(__ENV.RPS || 500),
      timeUnit: '1s',
      duration: __ENV.DURATION || '20s',
      preAllocatedVUs: 50,
      maxVUs: 200,
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    checks: ['rate>=0.99'],
    http_req_duration: ['p(95)<30'],
  },
};

export default function () {
  const randomInvalidId = 10000000 + Math.floor(Math.random() * 89999999);
  const res = http.get(`${BASE_URL}/shop/${randomInvalidId}`);
  const blocked = check(res, {
    'rejected cleanly with SHOP_NOT_EXIST(2001)': (r) => r.status === 200 && r.json('code') === 2001,
  });
  if (blocked) bloomRejected.add(1);
}
