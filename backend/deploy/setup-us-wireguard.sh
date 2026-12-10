#!/usr/bin/env bash
# Aegis VPN — United States WireGuard Server Bootstrap Script (Ubuntu 22.04/24.04 / Debian 12)
# Run as root on a US-based VPS (e.g., Ashburn VA, New York NY, Dallas TX, San Jose CA):
#   sudo bash setup-us-wireguard.sh
set -euo pipefail

WG_IFACE="${WG_IFACE:-wg0}"
WG_PORT="${WG_PORT:-51820}"
WG_IPV4_CIDR="${WG_IPV4_CIDR:-10.66.0.1/16}"
WG_IPV6_CIDR="${WG_IPV6_CIDR:-fd42:42:42::1/64}"
WAN_IFACE="$(ip -4 route list default | awk '{print $5; exit}')"

if [ -z "$WAN_IFACE" ]; then
  echo "ERROR: Could not determine default WAN network interface."
  exit 1
fi

echo "==> Installing WireGuard, iptables, and UFW..."
apt-get update -y
apt-get install -y wireguard wireguard-tools iptables ufw curl

echo "==> Generating Curve25519 server keypair (private key stays strictly on this server)..."
mkdir -p /etc/wireguard
chmod 700 /etc/wireguard
if [ ! -f /etc/wireguard/privatekey ]; then
  umask 077
  wg genkey | tee /etc/wireguard/privatekey | wg pubkey > /etc/wireguard/publickey
fi
SERVER_PRIV_KEY="$(cat /etc/wireguard/privatekey)"
SERVER_PUB_KEY="$(cat /etc/wireguard/publickey)"

echo "==> Enabling persistent IPv4 and IPv6 kernel forwarding..."
cat >/etc/sysctl.d/99-aegis-wireguard.conf <<EOF
net.ipv4.ip_forward = 1
net.ipv6.conf.all.forwarding = 1
EOF
sysctl --system

echo "==> Writing /etc/wireguard/${WG_IFACE}.conf (with NAT masquerade and TCP MSS clamping)..."
umask 077
cat >/etc/wireguard/${WG_IFACE}.conf <<EOF
[Interface]
Address = ${WG_IPV4_CIDR}, ${WG_IPV6_CIDR}
ListenPort = ${WG_PORT}
PrivateKey = ${SERVER_PRIV_KEY}
SaveConfig = false

# IPv4 & IPv6 NAT + TCP MSS clamping for reliable mobile Wi-Fi/LTE browsing
PostUp = iptables -A FORWARD -i %i -j ACCEPT; iptables -A FORWARD -o %i -j ACCEPT; iptables -t nat -A POSTROUTING -o ${WAN_IFACE} -j MASQUERADE; iptables -t mangle -A FORWARD -i %i -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu
PostUp = ip6tables -A FORWARD -i %i -j ACCEPT; ip6tables -A FORWARD -o %i -j ACCEPT; ip6tables -t nat -A POSTROUTING -o ${WAN_IFACE} -j MASQUERADE
PostDown = iptables -D FORWARD -i %i -j ACCEPT; iptables -D FORWARD -o %i -j ACCEPT; iptables -t nat -D POSTROUTING -o ${WAN_IFACE} -j MASQUERADE; iptables -t mangle -D FORWARD -i %i -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu
PostDown = ip6tables -D FORWARD -i %i -j ACCEPT; ip6tables -D FORWARD -o %i -j ACCEPT; ip6tables -t nat -D POSTROUTING -o ${WAN_IFACE} -j MASQUERADE
EOF

echo "==> Opening UDP port ${WG_PORT} in firewall..."
ufw allow "${WG_PORT}/udp" || true

echo "==> Starting and enabling wg-quick@${WG_IFACE}..."
systemctl enable --now "wg-quick@${WG_IFACE}"

PUBLIC_IP="$(curl -4 -s https://api.ipify.org || hostname -I | awk '{print $1}')"

echo ""
echo "======================================================================"
echo "  Aegis United States WireGuard Server is ONLINE!"
echo "======================================================================"
echo "  US Endpoint (PINNED_US_WG_ENDPOINT):   ${PUBLIC_IP}:${WG_PORT}"
echo "  Server Public Key (PINNED_US_WG_PUBLIC_KEY): ${SERVER_PUB_KEY}"
echo "  WAN Interface:                         ${WAN_IFACE}"
echo ""
echo "  Option A (Multi-device dynamic provisioning):"
echo "    Run backend/agent/wg-node-agent.js behind HTTPS (Caddy/Nginx) and"
echo "    register this US server in Aegis Backend POST /api/v1/admin/servers."
echo ""
echo "  Option B (Single-device direct registration):"
echo "    sudo wg set ${WG_IFACE} peer <ANDROID_DEVICE_PUBLIC_KEY> allowed-ips 10.66.0.2/32"
echo "======================================================================"
