// Counts requests in shared memory. NGINX's own limiter cannot express five an hour.
const REGISTRATIONS_PER_HOUR = 5;
const REQUESTS_PER_MINUTE = 100;

const MESSAGES = {
  404: 'Not found',
  413: 'The request is too large',
  429: 'Too many requests. Try again later',
  503: 'The service is unavailable. Try again',
};

// Returns '1' when the client is over its limit, otherwise ''.
function check(r) {
  if (r.uri === '/healthz') return '';
  const registering = r.method === 'POST' && /^\/api\/v1\/auth\/register\/?$/.test(r.uri);
  const counter = registering ? ngx.shared.registrations : ngx.shared.requests;
  const limit = registering ? REGISTRATIONS_PER_HOUR : REQUESTS_PER_MINUTE;
  return counter.incr(r.remoteAddress, 1, 0) > limit ? '1' : '';
}

// Uses the error format from the API contracts.
function error(r) {
  const status = Number(r.variables.status);
  r.headersOut['Content-Type'] = 'application/json';
  r.return(status, JSON.stringify({
    status: status,
    message: MESSAGES[status] || 'Request failed',
    errors: [],
    timestamp: new Date().toISOString(),
  }));
}

export default { check, error };
