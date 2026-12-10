-- Aegis VPN PostgreSQL Production Schema
-- Normalized relational schema for global WireGuard fleet, peer allocation, IP reputation, and subscriptions.

CREATE EXTENSION IF NOT EXISTS "pgcrypto";

CREATE TABLE IF NOT EXISTS countries (
    code CHAR(2) PRIMARY KEY,
    name VARCHAR(64) NOT NULL,
    region VARCHAR(64) NOT NULL,
    default_tier VARCHAR(16) NOT NULL CHECK (default_tier IN ('FREE', 'PREMIUM')),
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS users (
    firebase_uid VARCHAR(128) PRIMARY KEY,
    email VARCHAR(255) UNIQUE,
    display_name VARCHAR(80) NOT NULL DEFAULT 'Aegis Member',
    role VARCHAR(16) NOT NULL DEFAULT 'USER' CHECK (role IN ('USER', 'ADMIN')),
    subscription_tier VARCHAR(16) NOT NULL DEFAULT 'FREE' CHECK (subscription_tier IN ('FREE', 'PREMIUM')),
    dedicated_ip INET,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS vpn_servers (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    country_code CHAR(2) NOT NULL REFERENCES countries(code) ON UPDATE CASCADE,
    city VARCHAR(64) NOT NULL,
    hostname VARCHAR(128) NOT NULL UNIQUE,
    endpoint VARCHAR(128) NOT NULL,
    public_ip INET NOT NULL,
    wg_public_key VARCHAR(64) NOT NULL,
    allowed_ips VARCHAR(128) NOT NULL DEFAULT '0.0.0.0/0, ::/0',
    dns_servers VARCHAR(128) NOT NULL DEFAULT '1.1.1.1, 9.9.9.9',
    mtu INTEGER NOT NULL DEFAULT 1420 CHECK (mtu BETWEEN 1280 AND 1500),
    subnet_cidr CIDR NOT NULL DEFAULT '10.66.0.0/16',
    tier VARCHAR(16) NOT NULL DEFAULT 'FREE' CHECK (tier IN ('FREE', 'PREMIUM')),
    dedicated_ip_capable BOOLEAN NOT NULL DEFAULT FALSE,
    operational BOOLEAN NOT NULL DEFAULT FALSE,
    server_load INTEGER NOT NULL DEFAULT 0 CHECK (server_load BETWEEN 0 AND 100),
    uptime_percent INTEGER NOT NULL DEFAULT 100 CHECK (uptime_percent BETWEEN 0 AND 100),
    reputation_score INTEGER NOT NULL DEFAULT 80 CHECK (reputation_score BETWEEN 0 AND 100),
    reputation_status VARCHAR(16) NOT NULL DEFAULT 'UNVERIFIED'
        CHECK (reputation_status IN ('CLEAN', 'MODERATE', 'FLAGGED', 'UNVERIFIED')),
    asn_type VARCHAR(64) NOT NULL DEFAULT 'DATACENTER',
    agent_api_url VARCHAR(255),
    last_health_check_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_vpn_servers_operational_country
    ON vpn_servers (operational, country_code);

CREATE TABLE IF NOT EXISTS wireguard_peers (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_uid VARCHAR(128) NOT NULL REFERENCES users(firebase_uid) ON DELETE CASCADE,
    server_id UUID NOT NULL REFERENCES vpn_servers(id) ON DELETE CASCADE,
    client_public_key VARCHAR(64) NOT NULL,
    assigned_ipv4 INET NOT NULL,
    assigned_ipv6 INET,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    expires_at TIMESTAMPTZ NOT NULL DEFAULT (NOW() + INTERVAL '24 hours'),
    revoked_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (server_id, client_public_key),
    UNIQUE (server_id, assigned_ipv4)
);

CREATE INDEX IF NOT EXISTS idx_wireguard_peers_active_expiry
    ON wireguard_peers (active, expires_at);

CREATE TABLE IF NOT EXISTS ip_reputation_checks (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    server_id UUID REFERENCES vpn_servers(id) ON DELETE SET NULL,
    ip_address INET NOT NULL,
    provider VARCHAR(64) NOT NULL,
    reputation_score INTEGER NOT NULL CHECK (reputation_score BETWEEN 0 AND 100),
    status VARCHAR(16) NOT NULL CHECK (status IN ('CLEAN', 'MODERATE', 'FLAGGED', 'UNVERIFIED')),
    asn VARCHAR(32),
    organization VARCHAR(128),
    asn_type VARCHAR(64),
    datacenter_detected BOOLEAN NOT NULL DEFAULT FALSE,
    checked_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_ip_reputation_ip_time
    ON ip_reputation_checks (ip_address, checked_at DESC);

CREATE TABLE IF NOT EXISTS subscriptions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_uid VARCHAR(128) NOT NULL REFERENCES users(firebase_uid) ON DELETE CASCADE,
    platform VARCHAR(32) NOT NULL CHECK (platform IN ('android_play_billing', 'stripe', 'admin_grant')),
    product_id VARCHAR(64) NOT NULL,
    purchase_token_hash CHAR(64) NOT NULL UNIQUE,
    status VARCHAR(24) NOT NULL CHECK (status IN ('ACTIVE', 'EXPIRED', 'CANCELED', 'PENDING')),
    expires_at TIMESTAMPTZ,
    verified_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS connection_errors (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_uid VARCHAR(128) REFERENCES users(firebase_uid) ON DELETE SET NULL,
    server_id UUID REFERENCES vpn_servers(id) ON DELETE SET NULL,
    error_code VARCHAR(64) NOT NULL,
    message TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_connection_errors_time
    ON connection_errors (created_at DESC);

-- Seed supported 18-country catalog metadata (NO fake VPN servers are seeded)
INSERT INTO countries (code, name, region, default_tier) VALUES
    ('US', 'United States', 'North America', 'FREE'),
    ('GB', 'United Kingdom', 'Europe', 'FREE'),
    ('DE', 'Germany', 'Europe', 'FREE'),
    ('FR', 'France', 'Europe', 'PREMIUM'),
    ('CA', 'Canada', 'North America', 'FREE'),
    ('NL', 'Netherlands', 'Europe', 'FREE'),
    ('SG', 'Singapore', 'Asia Pacific', 'FREE'),
    ('JP', 'Japan', 'Asia Pacific', 'PREMIUM'),
    ('AU', 'Australia', 'Asia Pacific', 'PREMIUM'),
    ('IN', 'India', 'Asia Pacific', 'PREMIUM'),
    ('CH', 'Switzerland', 'Europe', 'PREMIUM'),
    ('SE', 'Sweden', 'Europe', 'PREMIUM'),
    ('IT', 'Italy', 'Europe', 'PREMIUM'),
    ('ES', 'Spain', 'Europe', 'PREMIUM'),
    ('BR', 'Brazil', 'South America', 'PREMIUM'),
    ('KR', 'South Korea', 'Asia Pacific', 'PREMIUM'),
    ('TR', 'Turkey', 'Europe / Asia', 'PREMIUM'),
    ('AE', 'UAE', 'Middle East', 'PREMIUM')
ON CONFLICT (code) DO NOTHING;
