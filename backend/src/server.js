'use strict';

require('dotenv').config();
const crypto = require('node:crypto');
const express = require('express');
const helmet = require('helmet');
const cors = require('cors');
const rateLimit = require('express-rate-limit');
const { Pool } = require('pg');
const admin = require('firebase-admin');

// --- Optional Firebase Admin Initialization (for Admin Dashboard users) ---
let firebaseReady = false;
if (!admin.apps.length && (process.env.FIREBASE_SERVICE_ACCOUNT_JSON || process.env.GOOGLE_APPLICATION_CREDENTIALS)) {
  try {
    if (process.env.FIREBASE_SERVICE_ACCOUNT_JSON) {
      const serviceAccount = JSON.parse(process.env.FIREBASE_SERVICE_ACCOUNT_JSON);
      admin.initializeApp({ credential: admin.credential.cert(serviceAccount) });
    } else {
      admin.initializeApp();
    }
    firebaseReady = true;
  } catch (err) {
    console.warn('Firebase Admin initialization skipped:', err.message);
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

// Global and endpoint-specific rate limits
const globalLimiter = rateLimit({
  windowMs: 60 * 1000,
  max: 120,
  standardHeaders: true,
  legacyHeaders: false,
});
const authLimiter = rateLimit({
  windowMs: 60 * 1000,
  max: 25,
  standardHeaders: true,
  legacyHeaders: false,
  message: { error: 'Too many authentication attempts. Try again shortly.' },
});
const provisionLimiter = rateLimit({
  windowMs: 60 * 1000,
  max: 20,
  standardHeaders: true,
  legacyHeaders: false,
  message: { error: 'Too many VPN configuration requests. Please wait a minute.' },
});
app.use(globalLimiter);

const adminEmails = new Set(
  (process.env.ADMIN_EMAILS || '')
    .split(',')
    .map((e) => e.trim().toLowerCase())
    .filter(Boolean)
);

// Signing secret for short-lived device Bearer tokens (in-memory random fallback if unset in dev)
const DEVICE_TOKEN_SECRET = process.env.DEVICE_TOKEN_SECRET || crypto.randomBytes(32).toString('hex');
const PEER_TTL_HOURS = Math.max(1, Math.min(168, Number(process.env.PEER_CONFIG_TTL_HOURS || 24)));
const WG_AGENT_SHARED_SECRET = process.env.WG_AGENT_SHARED_SECRET || '';
const WG_AGENT_ALLOWED_HOSTS = new Set(
  (process.env.WG_AGENT_ALLOWED_HOSTS || '')
    .split(',')
    .map((h) => h.trim().toLowerCase())
    .filter(Boolean)
);

const WG_KEY_REGEX = /^[A-Za-z0-9+/]{42,43}=$/;
const IPV4_REGEX = /^(?:(?:25[0-5]|2[0-4]\d|1?\d?\d)\.){3}(?:25[0-5]|2[0-4]\d|1?\d?\d)$/;
const UUID_REGEX = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

// --- HMAC-SHA256 Signed Short-Lived Device Tokens ---
function signDeviceToken(payloadObj) {
  const payloadB64 = Buffer.from(JSON.stringify(payloadObj), 'utf8').toString('base64url');
  const sig = crypto.createHmac('sha256', DEVICE_TOKEN_SECRET).update(payloadB64).digest('base64url');
  return `aegis_dev.${payloadB64}.${sig}`;
}

function verifyDeviceToken(token) {
  if (typeof token !== 'string' || !token.startsWith('aegis_dev.')) return null;
  const parts = token.split('.');
  if (parts.length !== 3) return null;
  const [, payloadB64, sigB64] = parts;
  const expectedSig = crypto.createHmac('sha256', DEVICE_TOKEN_SECRET).update(payloadB64).digest('base64url');
  const a = Buffer.from(sigB64);
  const b = Buffer.from(expectedSig);
  if (a.length !== b.length || !crypto.timingSafeEqual(a, b)) return null;
  try {
    const parsed = JSON.parse(Buffer.from(payloadB64, 'base64url').toString('utf8'));
    if (!parsed.exp || Date.now() > Number(parsed.exp)) return null;
    if (!parsed.pubKey || !WG_KEY_REGEX.test(parsed.pubKey)) return null;
    return parsed;
  } catch {
    return null;
  }
}

// --- SSRF-Safe Regional WireGuard Node Agent Caller ---
function isAllowedAgentUrl(rawUrl) {
  try {
    const u = new URL(rawUrl);
    if (u.protocol !== 'https:') return false;
    const host = u.hostname.toLowerCase();
    if (host === 'localhost' || host === '127.0.0.1' || host === '::1' || host.startsWith('169.254.')) {
      return false;
    }
    if (WG_AGENT_ALLOWED_HOSTS.size > 0 && !WG_AGENT_ALLOWED_HOSTS.has(host)) {
      return false;
    }
    return true;
  } catch {
    return false;
  }
}

async function callNodeAgent(agentBaseUrl, path, method = 'POST', bodyObj = null) {
  if (!agentBaseUrl || !WG_AGENT_SHARED_SECRET || !isAllowedAgentUrl(agentBaseUrl)) {
    return { skipped: true };
  }
  const cleanBase = agentBaseUrl.replace(/\/+$/, '');
  const targetUrl = `${cleanBase}${path}`;
  const timestamp = String(Math.floor(Date.now() / 1000));
  const rawBody = bodyObj ? JSON.stringify(bodyObj) : '';
  const signature = crypto
    .createHmac('sha256', WG_AGENT_SHARED_SECRET)
    .update(`${timestamp}.${rawBody}`)
    .digest('hex');

  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), 8000);
  try {
    const resp = await fetch(targetUrl, {
      method,
      headers: {
        'Content-Type': 'application/json',
        'X-Aegis-Timestamp': timestamp,
        'X-Aegis-Signature': signature,
      },
      body: bodyObj ? rawBody : undefined,
      signal: controller.signal,
    });
    const text = await resp.text();
    let json = null;
    try {
      json = text ? JSON.parse(text) : null;
    } catch {
      json = null;
    }
    if (!resp.ok) {
      throw new Error(`Node agent HTTP ${resp.status}: ${json?.error || text.slice(0, 120)}`);
    }
    return { ok: true, data: json };
  } finally {
    clearTimeout(timeout);
  }
}

// --- Device Token Issuance (for Android Keystore WireGuard clients) ---
app.post('/api/v1/auth/device-token', authLimiter, async (req, res) => {
  const { clientPublicKey } = req.body || {};
  if (typeof clientPublicKey !== 'string' || !WG_KEY_REGEX.test(clientPublicKey.trim())) {
    return res.status(400).json({ error: 'Valid WireGuard Curve25519 Base64 clientPublicKey is required' });
  }
  const cleanKey = clientPublicKey.trim();
  const keyHash = crypto.createHash('sha256').update(cleanKey).digest('hex').slice(0, 24);
  const deviceUid = `device_${keyHash}`;
  const expMs = Date.now() + 6 * 60 * 60 * 1000; // 6-hour token lifetime

  try {
    await pool.query(
      `INSERT INTO users (firebase_uid, display_name, role)
       VALUES ($1, $2, 'USER')
       ON CONFLICT (firebase_uid) DO UPDATE SET updated_at = NOW()`,
      [deviceUid, `Android Device (${keyHash.slice(0, 8)})`]
    );
    const token = signDeviceToken({
      uid: deviceUid,
      pubKey: cleanKey,
      exp: expMs,
    });
    return res.json({
      token,
      expiresAtIso: new Date(expMs).toISOString(),
    });
  } catch (err) {
    return res.status(500).json({ error: 'Failed to issue device session token' });
  }
});

// --- Authentication & Authorization Middleware (supports Device Bearer Token & Firebase ID Token) ---
async function requireAuth(req, res, next) {
  try {
    const authHeader = req.headers.authorization || '';
    if (!authHeader.startsWith('Bearer ')) {
      return res.status(401).json({ error: 'Missing Bearer token' });
    }
    const rawToken = authHeader.slice(7).trim();

    // 1. Signed Android Device Token
    const deviceClaims = verifyDeviceToken(rawToken);
    if (deviceClaims) {
      const { rows } = await pool.query(
        `SELECT firebase_uid, email, display_name, role, subscription_tier, dedicated_ip
         FROM users WHERE firebase_uid = $1`,
        [deviceClaims.uid]
      );
      const dbUser = rows[0] || {
        firebase_uid: deviceClaims.uid,
        role: 'USER',
        subscription_tier: 'FREE',
        dedicated_ip: null,
      };
      req.user = {
        uid: deviceClaims.uid,
        devicePublicKey: deviceClaims.pubKey,
        email: dbUser.email || '',
        emailVerified: false,
        role: dbUser.role === 'ADMIN' ? 'ADMIN' : 'USER',
        subscriptionTier: dbUser.subscription_tier || 'FREE',
        dedicatedIp: dbUser.dedicated_ip || null,
      };
      return next();
    }

    // 2. Firebase ID Token (Admin Dashboard / Optional Google Auth)
    if (!firebaseReady) {
      return res.status(401).json({ error: 'Invalid or expired Bearer token' });
    }
    const decoded = await admin.auth().verifyIdToken(rawToken);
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
    return res.status(401).json({ error: 'Invalid or expired authentication token' });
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
  } catch {
    res.status(503).json({ status: 'degraded', error: 'Database unreachable' });
  }
});

// --- Country & Operational Server Discovery ---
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

// --- Live Server Availability & Health Check ---
app.get('/api/v1/servers/:serverId/health', requireAuth, async (req, res) => {
  const { serverId } = req.params;
  if (!UUID_REGEX.test(serverId)) {
    return res.status(400).json({ error: 'Invalid serverId format' });
  }
  const { rows, rowCount } = await pool.query(
    `SELECT id, country_code, operational, server_load, agent_api_url, last_health_check_at
     FROM vpn_servers WHERE id = $1`,
    [serverId]
  );
  if (rowCount === 0) {
    return res.status(404).json({ error: 'Server not found' });
  }
  const server = rows[0];
  let operational = server.operational;
  let serverLoad = server.server_load;
  let activePeers = 0;

  if (server.agent_api_url) {
    try {
      const agentHealth = await callNodeAgent(server.agent_api_url, '/agent/v1/health', 'GET');
      if (agentHealth.ok && agentHealth.data) {
        operational = Boolean(agentHealth.data.wgUp);
        serverLoad = Number(agentHealth.data.loadPercent ?? serverLoad);
        activePeers = Number(agentHealth.data.activePeers ?? 0);
        await pool.query(
          `UPDATE vpn_servers
           SET operational = $2, server_load = $3, last_health_check_at = NOW(), updated_at = NOW()
           WHERE id = $1`,
          [serverId, operational, Math.max(0, Math.min(100, serverLoad))]
        );
      }
    } catch {
      operational = false;
      await pool.query(
        `UPDATE vpn_servers SET operational = FALSE, last_health_check_at = NOW(), updated_at = NOW() WHERE id = $1`,
        [serverId]
      );
    }
  }

  return res.json({
    serverId: server.id,
    countryCode: server.country_code,
    operational,
    serverLoad,
    activePeers,
    checkedAtIso: new Date().toISOString(),
  });
});

// --- WireGuard Peer Provisioning (with TTL expiration & US node agent push) ---
app.post('/api/v1/servers/:serverId/provision', requireAuth, provisionLimiter, async (req, res) => {
  const { serverId } = req.params;
  if (!UUID_REGEX.test(serverId)) {
    return res.status(400).json({ error: 'Invalid serverId format' });
  }
  const { clientPublicKey } = req.body || {};
  if (typeof clientPublicKey !== 'string' || !WG_KEY_REGEX.test(clientPublicKey.trim())) {
    return res.status(400).json({ error: 'Valid WireGuard Curve25519 Base64 clientPublicKey required' });
  }
  const cleanPubKey = clientPublicKey.trim();

  // Enforce ownership: device token can only provision its own registered public key
  if (req.user.devicePublicKey && req.user.devicePublicKey !== cleanPubKey && req.user.role !== 'ADMIN') {
    return res.status(403).json({ error: 'Device token public key mismatch' });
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

  const expiresAt = new Date(Date.now() + PEER_TTL_HOURS * 60 * 60 * 1000);
  const existingPeer = await pool.query(
    `SELECT assigned_ipv4 FROM wireguard_peers WHERE server_id = $1 AND client_public_key = $2`,
    [serverId, cleanPubKey]
  );

  let assignedIpv4;
  if (existingPeer.rowCount > 0) {
    assignedIpv4 = existingPeer.rows[0].assigned_ipv4;
    await pool.query(
      `UPDATE wireguard_peers
       SET active = TRUE, revoked_at = NULL, expires_at = $3, updated_at = NOW()
       WHERE server_id = $1 AND client_public_key = $2`,
      [serverId, cleanPubKey, expiresAt]
    );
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
      `INSERT INTO wireguard_peers (user_uid, server_id, client_public_key, assigned_ipv4, active, expires_at)
       VALUES ($1, $2, $3, $4, TRUE, $5)`,
      [req.user.uid, serverId, cleanPubKey, assignedIpv4, expiresAt]
    );
  }

  // Push peer configuration to the regional WireGuard node agent (e.g. US VPS) over HMAC-signed HTTPS
  if (server.agent_api_url) {
    try {
      await callNodeAgent(server.agent_api_url, '/agent/v1/peers/upsert', 'POST', {
        clientPublicKey: cleanPubKey,
        assignedIpv4,
      });
    } catch (err) {
      await pool.query(
        `INSERT INTO connection_errors (user_uid, server_id, error_code, message)
         VALUES ($1, $2, 'AGENT_PROVISION_FAILED', $3)`,
        [req.user.uid, serverId, String(err.message || 'Node agent unreachable').slice(0, 400)]
      );
      return res.status(502).json({ error: 'Regional WireGuard node failed to register peer. Please retry.' });
    }
  }

  return res.json({
    serverId: server.id,
    interfaceAddress: `${assignedIpv4}/32`,
    serverPublicKey: server.wg_public_key,
    endpoint: server.endpoint,
    dnsServers: server.dns_servers,
    allowedIps: server.allowed_ips,
    mtu: server.mtu,
    persistentKeepalive: 25,
    expiresAtIso: expiresAt.toISOString(),
  });
});

// --- Peer Revocation Endpoint (called on disconnect or admin revoke) ---
app.post('/api/v1/servers/:serverId/revoke', requireAuth, async (req, res) => {
  const { serverId } = req.params;
  if (!UUID_REGEX.test(serverId)) {
    return res.status(400).json({ error: 'Invalid serverId format' });
  }
  const { clientPublicKey } = req.body || {};
  if (typeof clientPublicKey !== 'string' || !WG_KEY_REGEX.test(clientPublicKey.trim())) {
    return res.status(400).json({ error: 'Valid clientPublicKey required' });
  }
  const cleanPubKey = clientPublicKey.trim();

  if (req.user.devicePublicKey && req.user.devicePublicKey !== cleanPubKey && req.user.role !== 'ADMIN') {
    return res.status(403).json({ error: 'Not authorized to revoke this peer' });
  }

  const serverRes = await pool.query(`SELECT agent_api_url FROM vpn_servers WHERE id = $1`, [serverId]);
  await pool.query(
    `UPDATE wireguard_peers
     SET active = FALSE, revoked_at = NOW(), updated_at = NOW()
     WHERE server_id = $1 AND client_public_key = $2`,
    [serverId, cleanPubKey]
  );

  if (serverRes.rowCount > 0 && serverRes.rows[0].agent_api_url) {
    await callNodeAgent(serverRes.rows[0].agent_api_url, '/agent/v1/peers/remove', 'POST', {
      clientPublicKey: cleanPubKey,
    }).catch(() => {});
  }

  return res.status(204).send();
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
  } catch {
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
        reputation_status, asn_type, agent_api_url)
     VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11,$12,$13,$14,$15,$16,$17,$18)
     RETURNING *`,
    [
      String(b.countryCode || 'US').toUpperCase().slice(0, 2),
      String(b.city || '').slice(0, 64),
      String(b.hostname || '').slice(0, 128),
      String(b.endpoint || '').slice(0, 128),
      String(b.publicIp || '198.51.100.1'),
      String(b.publicKey).trim(),
      String(b.allowedIps || '0.0.0.0/0, ::/0').slice(0, 128),
      String(b.dnsServers || '1.1.1.1, 1.0.0.1').slice(0, 128),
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
      b.agentApiUrl && isAllowedAgentUrl(String(b.agentApiUrl)) ? String(b.agentApiUrl).slice(0, 255) : null,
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

// --- Background Expired-Peer Revocation Sweeper (runs every 15 minutes) ---
async function sweepExpiredPeers() {
  try {
    const { rows } = await pool.query(
      `SELECT p.id, p.client_public_key, s.agent_api_url
       FROM wireguard_peers p
       JOIN vpn_servers s ON s.id = p.server_id
       WHERE p.active = TRUE AND p.expires_at <= NOW()
       LIMIT 100`
    );
    for (const row of rows) {
      if (row.agent_api_url) {
        await callNodeAgent(row.agent_api_url, '/agent/v1/peers/remove', 'POST', {
          clientPublicKey: row.client_public_key,
        }).catch(() => {});
      }
      await pool.query(
        `UPDATE wireguard_peers SET active = FALSE, revoked_at = NOW(), updated_at = NOW() WHERE id = $1`,
        [row.id]
      );
    }
  } catch (err) {
    console.warn('Expired peer sweep skipped:', err.message);
  }
}
setInterval(sweepExpiredPeers, 15 * 60 * 1000).unref();

const port = Number(process.env.PORT || 8443);
app.listen(port, () => {
  console.log(`Aegis VPN backend listening on port ${port}`);
});
