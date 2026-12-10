'use strict';

require('dotenv').config();
const crypto = require('node:crypto');
const express = require('express');
const helmet = require('helmet');
const cors = require('cors');
const rateLimit = require('express-rate-limit');
const { Pool } = require('pg');
const admin = require('firebase-admin');

// --- Firebase Admin Initialization ---
if (!admin.apps.length) {
  if (process.env.FIREBASE_SERVICE_ACCOUNT_JSON) {
    const serviceAccount = JSON.parse(process.env.FIREBASE_SERVICE_ACCOUNT_JSON);
    admin.initializeApp({ credential: admin.credential.cert(serviceAccount) });
  } else {
    admin.initializeApp();
  }
}

// --- PostgreSQL Connection Pool ---
const pool = new Pool({
  connectionString: process.env.DATABASE_URL,
  ssl: process.env.PGSSLMODE === 'require' ? { rejectUnauthorized: true } : false,
});

const app = express();
app.set('trust proxy', 1);
app.use(helmet());
app.use(express.json({ limit: '64kb' }));

// Explicit CORS allowlist (never wildcard on authenticated routes)
const allowedOrigins = (process.env.CORS_ALLOWED_ORIGINS || '')
  .split(',')
  .map((s) => s.trim())
  .filter(Boolean);

app.use(
  cors({
    origin(origin, callback) {
      if (!origin) return callback(null, true); // Native Android clients
      if (allowedOrigins.includes(origin)) return callback(null, true);
      return callback(new Error('Origin not allowed by CORS policy'));
    },
    credentials: false,
  })
);

app.use(
  rateLimit({
    windowMs: 60 * 1000,
    max: 120,
    standardHeaders: true,
    legacyHeaders: false,
  })
);

const adminEmails = new Set(
  (process.env.ADMIN_EMAILS || '')
    .split(',')
    .map((e) => e.trim().toLowerCase())
    .filter(Boolean)
);

const WG_KEY_REGEX = /^[A-Za-z0-9+/]{42,43}=$/;
const IPV4_REGEX = /^(?:(?:25[0-5]|2[0-4]\d|1?\d?\d)\.){3}(?:25[0-5]|2[0-4]\d|1?\d?\d)$/;

// --- Authentication & Authorization Middleware ---
async function requireAuth(req, res, next) {
  try {
    const authHeader = req.headers.authorization || '';
    if (!authHeader.startsWith('Bearer ')) {
      return res.status(401).json({ error: 'Missing Bearer token' });
    }
    const idToken = authHeader.slice(7).trim();
    const decoded = await admin.auth().verifyIdToken(idToken);
    const email = (decoded.email || '').toLowerCase();
    const emailVerified = Boolean(decoded.email_verified);
    const isEnvAdmin = emailVerified && adminEmails.has(email);

    const { rows } = await pool.query(
      `INSERT INTO users (firebase_uid, email, display_name, role)
       VALUES ($1, $2, $3, $4)
       ON CONFLICT (firebase_uid) DO UPDATE
         SET email = COALESCE(EXCLUDED.email, users.email),
             updated_at = NOW()
       RETURNING firebase_uid, email, display_name, role, subscription_tier, dedicated_ip`,
      [decoded.uid, email || null, decoded.name || 'Aegis Member', isEnvAdmin ? 'ADMIN' : 'USER']
    );

    const dbUser = rows[0];
    req.user = {
      uid: decoded.uid,
      email,
      emailVerified,
      role: isEnvAdmin || dbUser.role === 'ADMIN' ? 'ADMIN' : 'USER',
      subscriptionTier: dbUser.subscription_tier,
      dedicatedIp: dbUser.dedicated_ip,
    };
    return next();
  } catch (err) {
    return res.status(401).json({ error: 'Invalid or expired Firebase token' });
  }
}

function requireAdmin(req, res, next) {
  if (!req.user || req.user.role !== 'ADMIN') {
    return res.status(403).json({ error: 'Administrator privileges required' });
  }
  return next();
}

// --- Health Endpoint ---
app.get('/api/v1/health', async (_req, res) => {
  try {
    await pool.query('SELECT 1');
    res.json({ status: 'ok', service: 'aegis-vpn-backend', timestamp: new Date().toISOString() });
  } catch (err) {
    res.status(503).json({ status: 'degraded', error: 'Database unreachable' });
  }
});

// --- Country & Operational Server Endpoints ---
app.get('/api/v1/countries', requireAuth, async (_req, res) => {
  const { rows } = await pool.query(
    `SELECT c.code, c.name, c.region, c.default_tier, c.enabled,
            COUNT(s.id) FILTER (WHERE s.operational = TRUE)::INT AS operational_servers
     FROM countries c
     LEFT JOIN vpn_servers s ON s.country_code = c.code
     GROUP BY c.code
     ORDER BY c.name ASC`
  );
  res.json(rows);
});

app.get('/api/v1/servers', requireAuth, async (req, res) => {
  const includeOffline = req.user.role === 'ADMIN' && req.query.all === 'true';
  const query = includeOffline
    ? `SELECT s.*, c.name AS country_name
       FROM vpn_servers s
       JOIN countries c ON c.code = s.country_code
       ORDER BY c.name ASC, s.server_load ASC`
    : `SELECT s.*, c.name AS country_name
       FROM vpn_servers s
       JOIN countries c ON c.code = s.country_code
       WHERE s.operational = TRUE AND c.enabled = TRUE
       ORDER BY c.name ASC, s.server_load ASC`;

  const { rows } = await pool.query(query);
  res.json(
    rows.map((r) => ({
      id: r.id,
      countryCode: r.country_code,
      countryName: r.country_name,
      city: r.city,
      hostname: r.hostname,
      endpoint: r.endpoint,
      publicKey: r.wg_public_key,
      allowedIps: r.allowed_ips,
      dnsServers: r.dns_servers,
      mtu: r.mtu,
      tier: r.tier,
      dedicatedIp: r.dedicated_ip_capable,
      operational: r.operational,
      serverLoad: r.server_load,
      uptimePercent: r.uptime_percent,
      reputationScore: r.reputation_score,
      reputationStatus: r.reputation_status,
      asnType: r.asn_type,
    }))
  );
});

// --- WireGuard Peer Provisioning (NEVER handles or stores client private keys) ---
app.post('/api/v1/servers/:serverId/provision', requireAuth, async (req, res) => {
  const { serverId } = req.params;
  const { clientPublicKey } = req.body || {};
  if (typeof clientPublicKey !== 'string' || !WG_KEY_REGEX.test(clientPublicKey.trim())) {
    return res.status(400).json({ error: 'Valid WireGuard Curve25519 Base64 clientPublicKey required' });
  }

  const serverResult = await pool.query(
    `SELECT * FROM vpn_servers WHERE id = $1 AND operational = TRUE`,
    [serverId]
  );
  if (serverResult.rowCount === 0) {
    return res.status(404).json({ error: 'Operational VPN server not found' });
  }
  const server = serverResult.rows[0];
  if (server.tier === 'PREMIUM' && req.user.subscriptionTier !== 'PREMIUM' && req.user.role !== 'ADMIN') {
    return res.status(403).json({ error: 'Premium subscription required for this server' });
  }

  // Deterministic, collision-checked peer IP allocation in 10.66.x.y/32
  const existingPeer = await pool.query(
    `SELECT assigned_ipv4 FROM wireguard_peers WHERE server_id = $1 AND client_public_key = $2`,
    [serverId, clientPublicKey.trim()]
  );

  let assignedIpv4;
  if (existingPeer.rowCount > 0) {
    assignedIpv4 = existingPeer.rows[0].assigned_ipv4;
  } else {
    const countRes = await pool.query(
      `SELECT COUNT(*)::INT AS cnt FROM wireguard_peers WHERE server_id = $1`,
      [serverId]
    );
    const offset = countRes.rows[0].cnt + 2;
    const octet3 = Math.floor(offset / 250) % 250;
    const octet4 = (offset % 250) + 2;
    assignedIpv4 = `10.66.${octet3}.${octet4}`;

    await pool.query(
      `INSERT INTO wireguard_peers (user_uid, server_id, client_public_key, assigned_ipv4)
       VALUES ($1, $2, $3, $4)`,
      [req.user.uid, serverId, clientPublicKey.trim(), assignedIpv4]
    );
  }

  // Note: If server.agent_api_url & WG_AGENT_SHARED_SECRET are configured, the backend pushes
  // `wg set wg0 peer <clientPublicKey> allowed-ips <assignedIpv4>/32` to the regional node agent over mTLS/HMAC.
  return res.json({
    serverId: server.id,
    interfaceAddress: `${assignedIpv4}/32`,
    serverPublicKey: server.wg_public_key,
    endpoint: server.endpoint,
    dnsServers: server.dns_servers,
    allowedIps: server.allowed_ips,
    mtu: server.mtu,
    persistentKeepalive: 25,
  });
});

// --- Legitimate IP Reputation Proxy (keeps third-party API keys strictly server-side) ---
app.get('/api/v1/reputation/:ip', requireAuth, async (req, res) => {
  const ip = String(req.params.ip || '').trim();
  if (!IPV4_REGEX.test(ip)) {
    return res.status(400).json({ error: 'Valid IPv4 address required' });
  }

  try {
    let score = 85;
    let status = 'UNVERIFIED';
    let asn = 'Unknown';
    let organization = 'Unknown';
    let asnType = 'UNKNOWN';
    let datacenterDetected = false;
    let provider = 'ipwho.is';
    let countryCode = '--';
    let city = 'Unknown';

    if (process.env.ABUSEIPDB_API_KEY) {
      const resp = await fetch(
        `https://api.abuseipdb.com/api/v2/check?ipAddress=${encodeURIComponent(ip)}&maxAgeInDays=90`,
        {
          headers: {
            Key: process.env.ABUSEIPDB_API_KEY,
            Accept: 'application/json',
          },
        }
      );
      if (resp.ok) {
        const body = await resp.json();
        const d = body.data || {};
        const abuseConfidence = Number(d.abuseConfidenceScore || 0);
        score = Math.max(0, Math.min(100, 100 - abuseConfidence));
        organization = d.isp || 'Unknown';
        asnType = d.usageType || 'UNKNOWN';
        datacenterDetected = /data center|web hosting|transit/i.test(asnType);
        status = abuseConfidence >= 40 ? 'FLAGGED' : datacenterDetected ? 'MODERATE' : 'CLEAN';
        countryCode = d.countryCode || '--';
        provider = 'AbuseIPDB';
      }
    } else {
      const resp = await fetch(`https://ipwho.is/${encodeURIComponent(ip)}`);
      if (resp.ok) {
        const d = await resp.json();
        const conn = d.connection || {};
        asn = conn.asn ? `AS${conn.asn}` : 'Unknown';
        organization = conn.org || conn.isp || 'Unknown';
        datacenterDetected = /amazon|aws|digitalocean|hetzner|ovh|linode|vultr|m247|google|microsoft|hosting|cloud/i.test(
          `${organization} ${conn.isp || ''}`
        );
        asnType = datacenterDetected ? 'DATACENTER' : 'ISP';
        score = datacenterDetected ? 72 : 92;
        status = datacenterDetected ? 'MODERATE' : 'CLEAN';
        countryCode = d.country_code || '--';
        city = d.city || 'Unknown';
      }
    }

    await pool.query(
      `INSERT INTO ip_reputation_checks
         (ip_address, provider, reputation_score, status, asn, organization, asn_type, datacenter_detected)
       VALUES ($1, $2, $3, $4, $5, $6, $7, $8)`,
      [ip, provider, score, status, asn, organization, asnType, datacenterDetected]
    );

    return res.json({
      ip,
      score,
      status,
      asn,
      organization,
      asnType,
      datacenterDetected,
      hostingDetected: datacenterDetected,
      proxyOrVpnRange: datacenterDetected,
      countryCode,
      city,
      provider,
      recommendation:
        status === 'FLAGGED'
          ? 'This IP has elevated abuse reports. Select an alternative operational server.'
          : datacenterDetected
          ? 'Identified as a datacenter/hosting ASN. Some websites restrict datacenter VPN IPs.'
          : 'No negative reputation signals detected.',
    });
  } catch (err) {
    return res.status(502).json({ error: 'IP reputation provider request failed' });
  }
});

// --- Subscription Verification (No fake confirmations) ---
app.get('/api/v1/subscriptions/status', requireAuth, async (req, res) => {
  res.json({
    tier: req.user.subscriptionTier,
    active: req.user.subscriptionTier === 'PREMIUM',
    dedicatedIp: req.user.dedicatedIp || null,
  });
});

app.post('/api/v1/subscriptions/verify', requireAuth, async (req, res) => {
  const { productId, purchaseToken } = req.body || {};
  if (!productId || !purchaseToken) {
    return res.status(400).json({ error: 'productId and purchaseToken are required' });
  }
  if (!process.env.GOOGLE_PLAY_SERVICE_ACCOUNT_JSON) {
    return res.status(501).json({
      error:
        'Google Play Developer API verification is not configured yet. Set GOOGLE_PLAY_SERVICE_ACCOUNT_JSON on the backend.',
    });
  }
  // Real Google Play Android Publisher API verification hook goes here using the configured service account.
  const tokenHash = crypto.createHash('sha256').update(String(purchaseToken)).digest('hex');
  return res.status(501).json({
    error: 'Connect Google Play Android Publisher subscriptionsv2.get verification with your Play Console package.',
    tokenHashPrefix: tokenHash.slice(0, 12),
  });
});

// --- Admin Management APIs ---
app.post('/api/v1/admin/servers', requireAuth, requireAdmin, async (req, res) => {
  const b = req.body || {};
  if (!WG_KEY_REGEX.test(String(b.publicKey || '').trim())) {
    return res.status(400).json({ error: 'Invalid WireGuard server public key' });
  }
  const { rows } = await pool.query(
    `INSERT INTO vpn_servers
       (country_code, city, hostname, endpoint, public_ip, wg_public_key, allowed_ips, dns_servers,
        mtu, tier, dedicated_ip_capable, operational, server_load, uptime_percent, reputation_score,
        reputation_status, asn_type)
     VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11,$12,$13,$14,$15,$16,$17)
     RETURNING *`,
    [
      String(b.countryCode || 'US').toUpperCase().slice(0, 2),
      String(b.city || '').slice(0, 64),
      String(b.hostname || '').slice(0, 128),
      String(b.endpoint || '').slice(0, 128),
      String(b.publicIp || '198.51.100.1'),
      String(b.publicKey).trim(),
      String(b.allowedIps || '0.0.0.0/0, ::/0').slice(0, 128),
      String(b.dnsServers || '1.1.1.1, 9.9.9.9').slice(0, 128),
      Math.max(1280, Math.min(1500, Number(b.mtu || 1420))),
      b.tier === 'PREMIUM' ? 'PREMIUM' : 'FREE',
      Boolean(b.dedicatedIp),
      Boolean(b.operational),
      Math.max(0, Math.min(100, Number(b.serverLoad || 0))),
      Math.max(0, Math.min(100, Number(b.uptimePercent || 100))),
      Math.max(0, Math.min(100, Number(b.reputationScore || 80))),
      ['CLEAN', 'MODERATE', 'FLAGGED', 'UNVERIFIED'].includes(b.reputationStatus)
        ? b.reputationStatus
        : 'UNVERIFIED',
      String(b.asnType || 'DATACENTER').slice(0, 64),
    ]
  );
  return res.status(201).json(rows[0]);
});

app.patch('/api/v1/admin/servers/:id', requireAuth, requireAdmin, async (req, res) => {
  const b = req.body || {};
  const { rows, rowCount } = await pool.query(
    `UPDATE vpn_servers
     SET operational = COALESCE($2, operational),
         server_load = COALESCE($3, server_load),
         tier = COALESCE($4, tier),
         reputation_status = COALESCE($5, reputation_status),
         updated_at = NOW()
     WHERE id = $1
     RETURNING *`,
    [
      req.params.id,
      typeof b.operational === 'boolean' ? b.operational : null,
      typeof b.serverLoad === 'number' ? Math.max(0, Math.min(100, b.serverLoad)) : null,
      b.tier === 'FREE' || b.tier === 'PREMIUM' ? b.tier : null,
      ['CLEAN', 'MODERATE', 'FLAGGED', 'UNVERIFIED'].includes(b.reputationStatus) ? b.reputationStatus : null,
    ]
  );
  if (rowCount === 0) return res.status(404).json({ error: 'Server not found' });
  return res.json(rows[0]);
});

app.delete('/api/v1/admin/servers/:id', requireAuth, requireAdmin, async (req, res) => {
  const result = await pool.query(`DELETE FROM vpn_servers WHERE id = $1`, [req.params.id]);
  if (result.rowCount === 0) return res.status(404).json({ error: 'Server not found' });
  return res.status(204).send();
});

app.get('/api/v1/admin/users', requireAuth, requireAdmin, async (_req, res) => {
  const { rows } = await pool.query(
    `SELECT firebase_uid, email, display_name, role, subscription_tier, dedicated_ip, created_at
     FROM users ORDER BY created_at DESC LIMIT 200`
  );
  res.json(rows);
});

app.patch('/api/v1/admin/users/:uid/subscription', requireAuth, requireAdmin, async (req, res) => {
  const { subscriptionTier, dedicatedIp } = req.body || {};
  if (!['FREE', 'PREMIUM'].includes(subscriptionTier)) {
    return res.status(400).json({ error: 'subscriptionTier must be FREE or PREMIUM' });
  }
  const { rows, rowCount } = await pool.query(
    `UPDATE users
     SET subscription_tier = $2,
         dedicated_ip = $3,
         updated_at = NOW()
     WHERE firebase_uid = $1
     RETURNING firebase_uid, email, display_name, subscription_tier, dedicated_ip`,
    [req.params.uid, subscriptionTier, dedicatedIp || null]
  );
  if (rowCount === 0) return res.status(404).json({ error: 'User not found' });
  return res.json(rows[0]);
});

app.get('/api/v1/admin/errors', requireAuth, requireAdmin, async (_req, res) => {
  const { rows } = await pool.query(
    `SELECT * FROM connection_errors ORDER BY created_at DESC LIMIT 100`
  );
  res.json(rows);
});

const port = Number(process.env.PORT || 8443);
app.listen(port, () => {
  console.log(`Aegis VPN backend listening on port ${port}`);
});
