# Aegis VPN — Deployment, WireGuard Server Setup, Testing & APK Build Guide

## 1. External Infrastructure Requirements

Aegis VPN never simulates VPN tunnels or displays fake servers. To connect over an encrypted WireGuard tunnel in production, configure:

1. **At least one Linux WireGuard VPN server** (Ubuntu 22.04/24.04 or Debian 12) with UDP port `51820` open.
2. **Firebase Auth & Cloud Firestore** (already provisioned for this Android applet; security rules in `/firestore.rules`).
3. **Optional Self-Hosted Node.js + PostgreSQL Backend (`/backend/`)** for automated WireGuard peer allocation, AbuseIPDB/IPQualityScore server-side IP reputation checks, and Google Play Billing receipt verification.
4. **Optional React Admin Dashboard (`/admin-panel/`)** (in addition to the built-in Android Admin Console for verified admins).

---

## 2. WireGuard Server Deployment (Ubuntu / Debian)

```bash
sudo apt update && sudo apt install -y wireguard ufw

# Generate server Curve25519 keypair (KEEP privatekey strictly on the server!)
umask 077
wg genkey | tee /etc/wireguard/privatekey | wg pubkey > /etc/wireguard/publickey

# Enable IPv4 and IPv6 packet forwarding
sudo sysctl -w net.ipv4.ip_forward=1
sudo sysctl -w net.ipv6.conf.all.forwarding=1
```

Create `/etc/wireguard/wg0.conf`:
```ini
[Interface]
Address = 10.66.66.1/24, fd42:42:42::1/64
ListenPort = 51820
PrivateKey = <CONTENTS_OF_/etc/wireguard/privatekey>
PostUp = ufw route allow in on wg0 out on eth0; iptables -t nat -I POSTROUTING -o eth0 -j MASQUERADE
PostDown = ufw route delete allow in on wg0 out on eth0; iptables -t nat -D POSTROUTING -o eth0 -j MASQUERADE
```

Start and register a device peer (copy the device's **Public Key** from Aegis VPN Dashboard):
```bash
sudo ufw allow 51820/udp
sudo systemctl enable --now wg-quick@wg0
sudo wg set wg0 peer <ANDROID_DEVICE_PUBLIC_KEY> allowed-ips 10.66.66.2/32
```

Then add the server's **Public Key** (`/etc/wireguard/publickey`) and `host:51820` endpoint in Aegis VPN (via **Add WireGuard Node** or the **Admin Console**).

---

## 3. PostgreSQL & Node.js Backend Deployment

```bash
# 1. Initialize PostgreSQL database
createdb aegis_vpn
psql -d aegis_vpn -f backend/db/schema.sql

# 2. Configure server-side secrets (never put these in the Android APK)
cp backend/.env.example backend/.env
# Fill DATABASE_URL, FIREBASE_SERVICE_ACCOUNT_JSON, ABUSEIPDB_API_KEY, GOOGLE_PLAY_SERVICE_ACCOUNT_JSON

# 3. Install dependencies and start behind HTTPS reverse proxy (Caddy/Nginx)
cd backend && npm install && npm start
```

---

## 4. React Admin Dashboard Deployment

```bash
cd admin-panel
npm install
VITE_API_BASE_URL=https://api.yourdomain.com npm run build
```

---

## 5. Testing Instructions

### Firestore Security Rules Tests (Local Emulator)
```bash
FIRESTORE_EMULATOR_HOST="127.0.0.1:8085" node --test firestore.test.js
```

### Android Unit & Robolectric Tests
```bash
./gradlew :app:testDebugUnitTest
```

### Live Tunnel Verification
1. Sign in with Google on an Android device.
2. Add your real WireGuard server endpoint and register the device's public key on the server.
3. Tap **Connect**, approve the Android `VpnService` consent dialog, and verify handshake completion.
4. Open **Diagnostics** and run a live check to verify the new public IP, DNS resolver binding, IPv6 protection, and IP reputation score.

---

## 6. Android APK / AAB Build Instructions

```bash
# Compile Kotlin and verify debug build
./gradlew :app:assembleDebug

# Generate signed Play Store App Bundle (configure KEYSTORE_PATH, STORE_PASSWORD, KEY_PASSWORD env vars)
./gradlew :app:bundleRelease
```
