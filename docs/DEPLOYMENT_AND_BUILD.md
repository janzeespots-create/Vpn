# Aegis VPN — United States WireGuard Infrastructure, Backend & Testing Guide

## 1. Architecture Overview

Aegis VPN establishes **real WireGuard encrypted tunnels** using Android's official `VpnService` + WireGuard `GoBackend` and verifies the actual public exit IP and country via HTTPS geolocation (`ipwho.is` / `ipapi.co`) before reporting `Connected · United States`.

- **No simulated tunnels or fake US labels:** Cloudflare WARP's built-in free Anycast fallback always exits at the nearest datacenter (e.g., Mumbai `BOM` when used in India). To route traffic out of a genuine **United States** IP from India or any country, connect to a **Unicast US WireGuard server**.
- **Zero hardcoded private keys:** Each Android device generates and encrypts its own Curve25519 keypair in **Android Keystore (AES-256-GCM)**. Only the device's **public key** is sent to the backend for peer registration.

---

## 2. United States WireGuard Server Deployment (Ubuntu 22.04/24.04 or Debian 12)

Provision a US VPS in a United States datacenter (e.g., Oracle Cloud Always Free Ashburn/San Jose, DigitalOcean NYC/SFO, Vultr Chicago/Dallas, or AWS `us-east-1`), open **UDP 51820** in your cloud security group, and run:

```bash
sudo bash backend/deploy/setup-us-wireguard.sh
```

This script configures:
- Curve25519 server keypair in `/etc/wireguard/privatekey` (strict `0600` permissions, never leaves the VPS) and `/etc/wireguard/publickey`
- Persistent kernel forwarding (`net.ipv4.ip_forward=1`, `net.ipv6.conf.all.forwarding=1`)
- IPv4/IPv6 NAT masquerading + TCP MSS clamping for reliable mobile browsing
- `wg-quick@wg0` systemd service on UDP `51820`

### Start the Regional WireGuard Node Agent (on the US VPS)

Run the included HMAC-authenticated peer management agent behind an HTTPS reverse proxy (Caddy or Nginx):

```bash
export WG_AGENT_SHARED_SECRET="$(openssl rand -hex 32)"
export AGENT_BIND_HOST="127.0.0.1"
export AGENT_PORT="9443"
export WG_INTERFACE="wg0"
sudo -E node backend/agent/wg-node-agent.js
```

---

## 3. Backend API Deployment (Node.js + PostgreSQL)

### Required Environment Variables (`backend/.env`)

| Variable | Description |
| --- | --- |
| `PORT` | Backend listening port (default `8443`) |
| `DATABASE_URL` | PostgreSQL connection string (`postgres://...`) |
| `DEVICE_TOKEN_SECRET` | 64-char hex HMAC secret for signing short-lived Android device Bearer tokens |
| `PEER_CONFIG_TTL_HOURS` | Hours before provisioned WireGuard peers expire & are revoked (default `24`) |
| `WG_AGENT_SHARED_SECRET` | Must match `WG_AGENT_SHARED_SECRET` on your US WireGuard node agent |
| `WG_AGENT_ALLOWED_HOSTS` | Comma-separated allowlist of trusted regional agent hostnames (e.g. `us-agent.yourdomain.com`) |
| `CORS_ALLOWED_ORIGINS` | Allowed Admin Panel origins (never `*`) |
| `ADMIN_EMAILS` | Comma-separated admin emails (when Firebase Admin is enabled) |
| `ABUSEIPDB_API_KEY` | Optional server-side IP reputation API key |

### Deploy Commands

```bash
# 1. Initialize PostgreSQL database & 18-country catalog
createdb aegis_vpn
psql -d aegis_vpn -f backend/db/schema.sql

# 2. Configure secrets on the server (never commit .env)
cp backend/.env.example backend/.env

# 3. Install dependencies and start behind HTTPS (Caddy/Nginx)
cd backend && npm install && npm start
```

Register your live US WireGuard server in PostgreSQL (or via `POST /api/v1/admin/servers`):

```sql
INSERT INTO vpn_servers (
  country_code, city, hostname, endpoint, public_ip, wg_public_key,
  dns_servers, mtu, tier, dedicated_ip_capable, operational,
  reputation_status, asn_type, agent_api_url
) VALUES (
  'US', 'New York', 'us-nyc-01', '<US_VPS_PUBLIC_IP>:51820', '<US_VPS_PUBLIC_IP>',
  '<CONTENTS_OF_/etc/wireguard/publickey>', '1.1.1.1, 1.0.0.1', 1280,
  'FREE', TRUE, TRUE, 'CLEAN', 'DEDICATED_US_WIREGUARD', 'https://us-agent.yourdomain.com'
);
```

---

## 4. Secure Configuration Management (Android APK & GitHub Releases)

Never hardcode private keys or admin credentials in the Android APK. Instead, configure either:

1. **Multi-Device Automated US Provisioning (Recommended):**
   Set `AEGIS_DEFAULT_BACKEND_URL=https://api.yourdomain.com` in the **AI Studio Secrets panel** or **GitHub Repository Secrets** before building the APK. Every phone installed in India or anywhere else will automatically authenticate with its Keystore public key, discover your operational **United States** server, register its peer with TTL expiration, and route traffic out of the US.
2. **Direct Pinned US Unicast Server:**
   Set `PINNED_US_WG_ENDPOINT=<US_IP>:51820` and `PINNED_US_WG_PUBLIC_KEY=<SERVER_PUB_KEY>` in Secrets before building the APK, and register the phone's Keystore public key on the US server (`sudo wg set wg0 peer <DEVICE_PUB_KEY> allowed-ips 10.66.0.2/32`).
3. **1-Tap `.conf` Import on Device:**
   Tap **US `.conf`** right on the Aegis VPN Home card to import any valid US WireGuard `.conf` file (e.g., from Proton VPN Free or your own US VPS). Keys are encrypted immediately in Android Keystore.

---

## 5. Testing & Troubleshooting

### Verify Real US Exit IP & Leak Protection
1. Open Aegis VPN → **Servers** tab → verify **🇺🇸 United States** shows **Available** with measured latency.
2. Tap **Connect to United States** and approve the Android VPN permission prompt.
3. Wait for the status chip to progress: `Establishing WireGuard handshake…` → `Verifying exit IP & geolocation…` → **`CONNECTED · UNITED STATES`**.
4. Open the **Inspect (Diagnostics)** tab and run a live check:
   - **Public IPv4** must belong to your United States server.
   - **DNS Guard** should show `1.1.1.1 / 1.0.0.1` (no ISP DNS leaks).
   - **IPv6 Guard** should confirm no unprotected IPv6 leak.
5. Open Chrome and visit `https://ipwho.is/` or `https://ifconfig.co/country` — it should report **United States**.

### Common Troubleshooting
- **Handshake timed out after 15s:** Ensure UDP port `51820` is open in your US cloud provider firewall AND `ufw`, and confirm your device's public key is registered in `sudo wg show wg0`.
- **Handshake succeeded, but no internet egress:** Check `sysctl net.ipv4.ip_forward` equals `1`, verify the `PostUp` NAT masquerade rule uses the correct WAN interface (`ip route get 1.1.1.1`), and confirm outbound UDP/TCP is allowed from the US VPS.
- **Website shows "Anonymous Proxy Detected":** Datacenter IPs can be flagged by strict sites. No legitimate VPN guarantees bypassing all detection—use Split Tunneling in **Settings** to bypass specific apps when needed.

### Build Debug / Release APK
```bash
./gradlew :app:assembleDebug
./gradlew :app:bundleRelease
```
