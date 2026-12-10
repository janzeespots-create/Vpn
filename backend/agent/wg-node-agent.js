'use strict';

/**
 * Aegis Regional WireGuard Node Agent (deploy on your United States Linux VPS)
 *
 * Receives HMAC-SHA256 authenticated requests from the Aegis Backend API to dynamically
 * add or revoke Android client public keys on the local WireGuard interface (`wg0`), and
 * reports live node health/load without ever exposing the server's WireGuard private key.
 *
 * Security:
 * - Strictly validates all public keys & IPs with regex before invoking `wg`.
 * - Uses `execFile` with explicit argument arrays (never shell interpolation).
 * - Verifies HMAC-SHA256 signature + 60-second replay window using `timingSafeEqual`.
 */

const crypto = require('node:crypto');
const http = require('node:http');
const os = require('node:os');
const { execFile } = require('node:child_process');

const PORT = Number(process.env.AGENT_PORT || 9443);
const BIND_HOST = process.env.AGENT_BIND_HOST || '127.0.0.1';
const WG_INTERFACE = process.env.WG_INTERFACE || 'wg0';
const SHARED_SECRET = process.env.WG_AGENT_SHARED_SECRET || '';

if (!SHARED_SECRET || SHARED_SECRET.length < 32) {
  console.error('FATAL: WG_AGENT_SHARED_SECRET (minimum 32 chars) must be set in environment.');
  process.exit(1);
}

const WG_KEY_REGEX = /^[A-Za-z0-9+/]{42,43}=$/;
const PEER_IPV4_REGEX = /^10\.66\.(?:25[0-5]|2[0-4]\d|1?\d?\d)\.(?:25[0-5]|2[0-4]\d|1?\d?\d)$/;

function runWg(args) {
  return new Promise((resolve, reject) => {
    execFile('wg', args, { timeout: 5000 }, (err, stdout, stderr) => {
      if (err) return reject(new Error(stderr?.trim() || err.message));
      resolve(stdout.trim());
    });
  });
}

function verifyHmac(req, rawBody) {
  const ts = String(req.headers['x-aegis-timestamp'] || '');
  const sig = String(req.headers['x-aegis-signature'] || '');
  const tsNum = Number(ts);
  if (!Number.isFinite(tsNum) || Math.abs(Math.floor(Date.now() / 1000) - tsNum) > 60) {
    return false;
  }
  const expected = crypto
    .createHmac('sha256', SHARED_SECRET)
    .update(`${ts}.${rawBody}`)
    .digest('hex');
  const a = Buffer.from(sig);
  const b = Buffer.from(expected);
  return a.length === b.length && crypto.timingSafeEqual(a, b);
}

function readBody(req) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    let total = 0;
    req.on('data', (chunk) => {
      total += chunk.length;
      if (total > 16384) {
        req.destroy();
        return reject(new Error('Payload too large'));
      }
      chunks.push(chunk);
    });
    req.on('end', () => resolve(Buffer.concat(chunks).toString('utf8')));
    req.on('error', reject);
  });
}

function sendJson(res, status, obj) {
  const body = JSON.stringify(obj);
  res.writeHead(status, { 'Content-Type': 'application/json' });
  res.end(body);
}

const server = http.createServer(async (req, res) => {
  try {
    const rawBody = await readBody(req);
    if (!verifyHmac(req, rawBody)) {
      return sendJson(res, 401, { error: 'Invalid or expired HMAC signature' });
    }

    if (req.method === 'GET' && req.url === '/agent/v1/health') {
      try {
        const dump = await runWg(['show', WG_INTERFACE, 'peers']);
        const activePeers = dump ? dump.split('\n').filter(Boolean).length : 0;
        const cpuCount = Math.max(1, os.cpus().length);
        const loadPercent = Math.min(100, Math.round((os.loadavg()[0] / cpuCount) * 100));
        return sendJson(res, 200, {
          wgUp: true,
          interface: WG_INTERFACE,
          activePeers,
          loadPercent,
          uptimeSec: Math.floor(os.uptime()),
        });
      } catch (err) {
        return sendJson(res, 503, { wgUp: false, error: err.message });
      }
    }

    if (req.method === 'POST' && req.url === '/agent/v1/peers/upsert') {
      const payload = JSON.parse(rawBody || '{}');
      const pubKey = String(payload.clientPublicKey || '').trim();
      const ipv4 = String(payload.assignedIpv4 || '').trim();
      if (!WG_KEY_REGEX.test(pubKey) || !PEER_IPV4_REGEX.test(ipv4)) {
        return sendJson(res, 400, { error: 'Invalid clientPublicKey or assignedIpv4' });
      }
      await runWg(['set', WG_INTERFACE, 'peer', pubKey, 'allowed-ips', `${ipv4}/32`]);
      return sendJson(res, 200, { status: 'registered', peer: pubKey, allowedIps: `${ipv4}/32` });
    }

    if (req.method === 'POST' && req.url === '/agent/v1/peers/remove') {
      const payload = JSON.parse(rawBody || '{}');
      const pubKey = String(payload.clientPublicKey || '').trim();
      if (!WG_KEY_REGEX.test(pubKey)) {
        return sendJson(res, 400, { error: 'Invalid clientPublicKey' });
      }
      await runWg(['set', WG_INTERFACE, 'peer', pubKey, 'remove']);
      return sendJson(res, 200, { status: 'revoked', peer: pubKey });
    }

    return sendJson(res, 404, { error: 'Not found' });
  } catch (err) {
    return sendJson(res, 500, { error: err.message || 'Agent error' });
  }
});

server.listen(PORT, BIND_HOST, () => {
  console.log(`Aegis WireGuard Node Agent listening on ${BIND_HOST}:${PORT} (${WG_INTERFACE})`);
});
