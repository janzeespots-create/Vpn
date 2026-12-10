import React, { useEffect, useState } from 'react';

const API_BASE = import.meta.env.VITE_API_BASE_URL || 'https://api.yourdomain.com';

const COUNTRIES = [
  ['US', 'United States'], ['GB', 'United Kingdom'], ['DE', 'Germany'], ['FR', 'France'],
  ['CA', 'Canada'], ['NL', 'Netherlands'], ['SG', 'Singapore'], ['JP', 'Japan'],
  ['AU', 'Australia'], ['IN', 'India'], ['CH', 'Switzerland'], ['SE', 'Sweden'],
  ['IT', 'Italy'], ['ES', 'Spain'], ['BR', 'Brazil'], ['KR', 'South Korea'],
  ['TR', 'Turkey'], ['AE', 'UAE'],
];

export default function App() {
  // Admin Firebase ID token held strictly in React memory (never localStorage)
  const [bearerToken, setBearerToken] = useState('');
  const [tab, setTab] = useState('servers');
  const [servers, setServers] = useState([]);
  const [users, setUsers] = useState([]);
  const [errors, setErrors] = useState([]);
  const [statusMessage, setStatusMessage] = useState('');
  const [form, setForm] = useState({
    countryCode: 'US',
    city: '',
    hostname: '',
    endpoint: '',
    publicIp: '',
    publicKey: '',
    tier: 'FREE',
    dedicatedIp: false,
    operational: true,
    serverLoad: 10,
  });

  async function apiFetch(path, options = {}) {
    const res = await fetch(`${API_BASE}${path}`, {
      ...options,
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${bearerToken}`,
        ...(options.headers || {}),
      },
    });
    if (!res.ok) {
      const err = await res.json().catch(() => ({ error: res.statusText }));
      throw new Error(err.error || 'Request failed');
    }
    return res.status === 204 ? null : res.json();
  }

  async function refreshAll() {
    if (!bearerToken) return;
    try {
      const [s, u, e] = await Promise.all([
        apiFetch('/api/v1/servers?all=true'),
        apiFetch('/api/v1/admin/users'),
        apiFetch('/api/v1/admin/errors'),
      ]);
      setServers(s);
      setUsers(u);
      setErrors(e);
      setStatusMessage('Connected to Aegis backend.');
    } catch (err) {
      setStatusMessage(`Error: ${err.message}`);
    }
  }

  useEffect(() => {
    if (bearerToken) refreshAll();
  }, [bearerToken]);

  async function handleAddServer(ev) {
    ev.preventDefault();
    try {
      await apiFetch('/api/v1/admin/servers', {
        method: 'POST',
        body: JSON.stringify(form),
      });
      setStatusMessage('Server added to WireGuard fleet.');
      refreshAll();
    } catch (err) {
      setStatusMessage(`Failed to add server: ${err.message}`);
    }
  }

  async function toggleServer(server) {
    try {
      await apiFetch(`/api/v1/admin/servers/${server.id}`, {
        method: 'PATCH',
        body: JSON.stringify({ operational: !server.operational }),
      });
      refreshAll();
    } catch (err) {
      setStatusMessage(`Update failed: ${err.message}`);
    }
  }

  async function deleteServer(id) {
    try {
      await apiFetch(`/api/v1/admin/servers/${id}`, { method: 'DELETE' });
      refreshAll();
    } catch (err) {
      setStatusMessage(`Delete failed: ${err.message}`);
    }
  }

  async function toggleUserPlan(user) {
    const nextTier = user.subscription_tier === 'PREMIUM' ? 'FREE' : 'PREMIUM';
    try {
      await apiFetch(`/api/v1/admin/users/${user.firebase_uid}/subscription`, {
        method: 'PATCH',
        body: JSON.stringify({ subscriptionTier: nextTier, dedicatedIp: user.dedicated_ip }),
      });
      refreshAll();
    } catch (err) {
      setStatusMessage(`Plan update failed: ${err.message}`);
    }
  }

  return (
    <div style={{ minHeight: '100vh', background: '#060914', color: '#F8FAFC', fontFamily: 'system-ui, sans-serif', padding: 24 }}>
      <header style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', borderBottom: '1px solid #23325A', paddingBottom: 16 }}>
        <div>
          <h1 style={{ margin: 0, fontSize: 24, color: '#38BDF8' }}>AEGIS VPN · Admin Dashboard</h1>
          <p style={{ margin: '4px 0 0', color: '#94A3B8', fontSize: 13 }}>
            WireGuard Fleet Management, IP Reputation, Subscriptions & Error Monitoring
          </p>
        </div>
        <div style={{ display: 'flex', gap: 8 }}>
          <input
            type="password"
            placeholder="Paste Firebase Admin ID Token"
            value={bearerToken}
            onChange={(e) => setBearerToken(e.target.value)}
            style={{ background: '#0C1226', color: '#F8FAFC', border: '1px solid #23325A', borderRadius: 8, padding: '8px 12px', width: 260 }}
          />
          <button onClick={refreshAll} style={{ background: '#38BDF8', color: '#060914', border: 'none', borderRadius: 8, padding: '8px 14px', fontWeight: 700, cursor: 'pointer' }}>
            Sync
          </button>
        </div>
      </header>

      {statusMessage && (
        <div style={{ marginTop: 14, padding: 12, background: '#131C36', border: '1px solid #23325A', borderRadius: 10, fontSize: 13 }}>
          {statusMessage}
        </div>
      )}

      <nav style={{ display: 'flex', gap: 10, marginTop: 20 }}>
        {['servers', 'users', 'errors'].map((t) => (
          <button
            key={t}
            onClick={() => setTab(t)}
            style={{
              background: tab === t ? '#8B5CF6' : '#0C1226',
              color: '#F8FAFC',
              border: '1px solid #23325A',
              borderRadius: 10,
              padding: '10px 18px',
              cursor: 'pointer',
              textTransform: 'capitalize',
            }}
          >
            {t}
          </button>
        ))}
      </nav>

      {tab === 'servers' && (
        <section style={{ display: 'grid', gridTemplateColumns: '1fr 2fr', gap: 20, marginTop: 20 }}>
          <form onSubmit={handleAddServer} style={{ background: '#0C1226', border: '1px solid #23325A', borderRadius: 14, padding: 18, display: 'flex', flexDirection: 'column', gap: 10 }}>
            <h2 style={{ margin: 0, fontSize: 18 }}>Add WireGuard Node</h2>
            <select value={form.countryCode} onChange={(e) => setForm({ ...form, countryCode: e.target.value })} style={{ padding: 8, background: '#131C36', color: '#F8FAFC', border: '1px solid #23325A', borderRadius: 8 }}>
              {COUNTRIES.map(([code, name]) => (
                <option key={code} value={code}>{name} ({code})</option>
              ))}
            </select>
            <input placeholder="City (e.g. Frankfurt)" value={form.city} onChange={(e) => setForm({ ...form, city: e.target.value })} required style={{ padding: 8, background: '#131C36', color: '#F8FAFC', border: '1px solid #23325A', borderRadius: 8 }} />
            <input placeholder="Hostname (e.g. de-fra-01)" value={form.hostname} onChange={(e) => setForm({ ...form, hostname: e.target.value })} required style={{ padding: 8, background: '#131C36', color: '#F8FAFC', border: '1px solid #23325A', borderRadius: 8 }} />
            <input placeholder="Endpoint (host:51820)" value={form.endpoint} onChange={(e) => setForm({ ...form, endpoint: e.target.value })} required style={{ padding: 8, background: '#131C36', color: '#F8FAFC', border: '1px solid #23325A', borderRadius: 8 }} />
            <input placeholder="Public IPv4" value={form.publicIp} onChange={(e) => setForm({ ...form, publicIp: e.target.value })} required style={{ padding: 8, background: '#131C36', color: '#F8FAFC', border: '1px solid #23325A', borderRadius: 8 }} />
            <input placeholder="WireGuard Server Public Key (Base64)" value={form.publicKey} onChange={(e) => setForm({ ...form, publicKey: e.target.value })} required style={{ padding: 8, background: '#131C36', color: '#F8FAFC', border: '1px solid #23325A', borderRadius: 8 }} />
            <select value={form.tier} onChange={(e) => setForm({ ...form, tier: e.target.value })} style={{ padding: 8, background: '#131C36', color: '#F8FAFC', border: '1px solid #23325A', borderRadius: 8 }}>
              <option value="FREE">FREE</option>
              <option value="PREMIUM">PREMIUM</option>
            </select>
            <label style={{ fontSize: 13 }}>
              <input type="checkbox" checked={form.dedicatedIp} onChange={(e) => setForm({ ...form, dedicatedIp: e.target.checked })} /> Dedicated IP Capable
            </label>
            <button type="submit" style={{ background: '#38BDF8', color: '#060914', border: 'none', borderRadius: 8, padding: 10, fontWeight: 700, cursor: 'pointer' }}>
              Provision Server Entry
            </button>
          </form>

          <div style={{ background: '#0C1226', border: '1px solid #23325A', borderRadius: 14, padding: 18 }}>
            <h2 style={{ marginTop: 0, fontSize: 18 }}>Configured Servers ({servers.length})</h2>
            {servers.length === 0 ? (
              <p style={{ color: '#94A3B8' }}>No operational servers configured yet.</p>
            ) : (
              servers.map((s) => (
                <div key={s.id} style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', padding: 12, borderBottom: '1px solid #23325A' }}>
                  <div>
                    <strong>{s.hostname}</strong> ({s.city}, {s.countryCode}) · <code>{s.endpoint}</code>
                    <div style={{ fontSize: 12, color: '#94A3B8' }}>
                      Tier: {s.tier} · Load: {s.serverLoad}% · Reputation: {s.reputationStatus} ({s.reputationScore}/100)
                    </div>
                  </div>
                  <div style={{ display: 'flex', gap: 8 }}>
                    <button onClick={() => toggleServer(s)} style={{ background: s.operational ? '#10B981' : '#64748B', color: '#060914', border: 'none', borderRadius: 6, padding: '6px 10px', cursor: 'pointer' }}>
                      {s.operational ? 'Enabled' : 'Disabled'}
                    </button>
                    <button onClick={() => deleteServer(s.id)} style={{ background: '#F43F5E', color: '#fff', border: 'none', borderRadius: 6, padding: '6px 10px', cursor: 'pointer' }}>
                      Remove
                    </button>
                  </div>
                </div>
              ))
            )}
          </div>
        </section>
      )}

      {tab === 'users' && (
        <section style={{ marginTop: 20, background: '#0C1226', border: '1px solid #23325A', borderRadius: 14, padding: 18 }}>
          <h2 style={{ marginTop: 0 }}>Users & Subscriptions ({users.length})</h2>
          {users.map((u) => (
            <div key={u.firebase_uid} style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', padding: 12, borderBottom: '1px solid #23325A' }}>
              <div>
                <strong>{u.display_name}</strong> ({u.email || u.firebase_uid})
                <div style={{ fontSize: 12, color: '#94A3B8' }}>
                  Tier: {u.subscription_tier} · Dedicated IP: {u.dedicated_ip || 'None'}
                </div>
              </div>
              <button onClick={() => toggleUserPlan(u)} style={{ background: '#8B5CF6', color: '#fff', border: 'none', borderRadius: 8, padding: '8px 12px', cursor: 'pointer' }}>
                Switch to {u.subscription_tier === 'PREMIUM' ? 'FREE' : 'PREMIUM'}
              </button>
            </div>
          ))}
        </section>
      )}

      {tab === 'errors' && (
        <section style={{ marginTop: 20, background: '#0C1226', border: '1px solid #23325A', borderRadius: 14, padding: 18 }}>
          <h2 style={{ marginTop: 0 }}>Connection Error Telemetry ({errors.length})</h2>
          {errors.map((e) => (
            <div key={e.id} style={{ padding: 10, borderBottom: '1px solid #23325A', fontSize: 13 }}>
              <strong style={{ color: '#F43F5E' }}>{e.error_code}</strong> — {e.message}
              <div style={{ fontSize: 11, color: '#94A3B8' }}>{e.created_at}</div>
            </div>
          ))}
        </section>
      )}
    </div>
  );
}
