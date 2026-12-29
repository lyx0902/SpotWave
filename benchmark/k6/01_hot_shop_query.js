import http from 'k6/http';
import { check } from 'k6';
import { Trend } from 'k6/metrics';

// Scenario 1: Hot Shop Query — Compare No-Cache DB vs L1(Caffeine)+L2(Redis) Multi-Level Cache
// Usage: k6 run -e MODE=cached benchmark/k6/01_hot_shop_query.js
//        k6 run -e MODE=nocache benchmark/k6/01_hot_shop_query.js

const BASE_URL = __ENV.BASE_URL || 'http://127.0.0.1:8081';
const MODE = __ENV.MODE || 'cached';
const SHOP_ID = __ENV.SHOP_ID || '1';

const queryLatency = new Trend('spotwave_shop_query_ms', true);

export const options = {
  scenarios: {
    hot_shop_read: {
      executor: 'constant-vus',
      vus: Number(__ENV.VUS || 100),
      duration: __ENV.DURATION || '30s',
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    checks: ['rate==1.0'],
    http_req_duration: MODE === 'cached' ? ['p(95)<25', 'p(99)<60'] : ['p(95)<250'],
  },
};

export default function () {
  const path = MODE === 'nocache' ? `/test/shop-no-cache/${SHOP_ID}` : `/shop/${SHOP_ID}`;
  const res = http.get(`${BASE_URL}${path}`);
  queryLatency.add(res.timings.duration);
  check(res, {
    'status is 200': (r) => r.status === 200,
    'payload success': (r) => r.json('success') === true,
  });
}
