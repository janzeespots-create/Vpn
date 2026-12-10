const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_123";
const BOB_UID = "bob_uid_456";
const ADMIN_UID = "admin_uid_789";
const VALID_WG_PUBKEY = "YWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXoxMjM0NTY=";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validUserProfile(uid, ts) {
  return {
    userId: uid,
    displayName: "Alice",
    autoConnect: false,
    killSwitch: false,
    dnsProtection: true,
    ipv6Protection: true,
    dnsProvider: "CLOUDFLARE",
    protocol: "WIREGUARD",
    language: "en",
    darkTheme: true,
    notificationsEnabled: true,
    subscriptionTier: "FREE",
    createdAt: ts,
    updatedAt: ts,
  };
}

function validServerPayload(ts, operational = true) {
  return {
    countryCode: "DE",
    countryName: "Germany",
    city: "Frankfurt",
    hostname: "de-fra-01",
    endpoint: "de-fra-01.aegis.example:51820",
    publicKey: VALID_WG_PUBKEY,
    allowedIps: "0.0.0.0/0, ::/0",
    dnsServers: "1.1.1.1, 9.9.9.9",
    mtu: 1420,
    tier: "FREE",
    dedicatedIp: false,
    operational,
    serverLoad: 18,
    uptimePercent: 99,
    reputationScore: 88,
    reputationStatus: "CLEAN",
    asnType: "DATACENTER",
    createdAt: ts,
    updatedAt: ts,
  };
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated users cannot read or write any collection", async () => {
  const unauth = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 2000);
  await assertFails(unauth.collection("users").doc(ALICE_UID).get());
  await assertFails(unauth.collection("users").doc(ALICE_UID).set(validUserProfile(ALICE_UID, now)));
  await assertFails(unauth.collection("vpn_servers").where("operational", "==", true).get());
});

test("User can create own FREE profile and update settings, but cannot self-escalate to PREMIUM or mutate createdAt", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);

  // Mirror Kotlin ensureUserProfile create payload
  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).set(validUserProfile(ALICE_UID, created))
  );

  // Mirror Kotlin updateUserSettings partial update
  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).update({
      killSwitch: true,
      dnsProvider: "QUAD9",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Block self-escalation to PREMIUM
  await assertFails(
    alice.collection("users").doc(ALICE_UID).update({
      subscriptionTier: "PREMIUM",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Block ghost fields (Shadow Update Test)
  await assertFails(
    alice.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Block future timestamp tampering
  await assertFails(
    alice.collection("users").doc(ALICE_UID).update({
      killSwitch: false,
      updatedAt: new Date(Date.now() + 120000),
    })
  );
});

test("Cross-user isolation blocks Bob from reading or modifying Alice's profile, custom servers, and logs", async () => {
  const created = new Date(Date.now() - 10000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(ALICE_UID).set(validUserProfile(ALICE_UID, created));
    await db.collection("users").doc(ALICE_UID).collection("custom_servers").doc("srv_1").set({
      userId: ALICE_UID,
      label: "Home WG",
      countryCode: "US",
      countryName: "United States",
      city: "New York",
      endpoint: "wg.home.example:51820",
      publicKey: VALID_WG_PUBKEY,
      interfaceAddress: "10.66.66.2/32",
      allowedIps: "0.0.0.0/0, ::/0",
      dnsServers: "1.1.1.1",
      mtu: 1420,
      persistentKeepalive: 25,
      createdAt: created,
      updatedAt: created,
    });
  });

  const bob = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bob.collection("users").doc(ALICE_UID).get());
  await assertFails(bob.collection("users").doc(ALICE_UID).collection("custom_servers").get());
  await assertFails(bob.collection("users").doc(ALICE_UID).collection("custom_servers").doc("srv_1").delete());
});

test("Authenticated owner can CRUD own custom_servers and create diagnostic_logs", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);

  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).collection("custom_servers").doc("wg_node_1").set({
      userId: ALICE_UID,
      label: "My Frankfurt WG",
      countryCode: "DE",
      countryName: "Germany",
      city: "Frankfurt",
      endpoint: "fra.example.com:51820",
      publicKey: VALID_WG_PUBKEY,
      interfaceAddress: "10.66.66.2/32",
      allowedIps: "0.0.0.0/0, ::/0",
      dnsServers: "1.1.1.1, 9.9.9.9",
      mtu: 1420,
      persistentKeepalive: 25,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).collection("custom_servers").get()
  );

  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).collection("diagnostic_logs").doc("diag_1").set({
      userId: ALICE_UID,
      serverId: "wg_node_1",
      serverLabel: "My Frankfurt WG",
      eventType: "DIAGNOSTIC",
      publicIp: "203.0.113.10",
      dnsLeakSafe: true,
      ipv6LeakSafe: true,
      latencyMs: 28,
      reputationStatus: "CLEAN",
      message: "WireGuard tunnel verified.",
      createdAt: created,
    })
  );

  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).collection("diagnostic_logs").get()
  );
});

test("vpn_servers: standard users can only list operational==true; non-admins and spoofed unverified emails cannot write", async () => {
  const created = new Date(Date.now() - 8000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("vpn_servers").doc("srv_online").set(validServerPayload(created, true));
    await db.collection("vpn_servers").doc("srv_offline").set(validServerPayload(created, false));
  });

  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  // Aligned Kotlin query: whereEqualTo("operational", true)
  await assertSucceeds(alice.collection("vpn_servers").where("operational", "==", true).get());
  // Unfiltered list query denied for regular user
  await assertFails(alice.collection("vpn_servers").get());
  // Non-admin cannot create server
  await assertFails(alice.collection("vpn_servers").doc("srv_hack").set(validServerPayload(created, true)));

  // Email spoofing test: matching admin email with email_verified: false MUST fail
  const spoofedAdmin = testEnv.authenticatedContext("spoof_uid", {
    email: "aminasahab87@gmail.com",
    email_verified: false,
  }).firestore();
  await assertFails(
    spoofedAdmin.collection("vpn_servers").doc("srv_spoof").set(validServerPayload(created, true))
  );

  // Verified admin succeeds on create, update, and unfiltered list
  const verifiedAdmin = testEnv.authenticatedContext(ADMIN_UID, {
    email: "aminasahab87@gmail.com",
    email_verified: true,
  }).firestore();
  await assertSucceeds(
    verifiedAdmin.collection("vpn_servers").doc("srv_admin_1").set(validServerPayload(created, true))
  );
  await assertSucceeds(
    verifiedAdmin.collection("vpn_servers").doc("srv_admin_1").update({
      operational: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertSucceeds(verifiedAdmin.collection("vpn_servers").get());
});
