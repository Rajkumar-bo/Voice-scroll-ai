const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_01";
const BOB_UID = "bob_uid_02";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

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

test("Unauthenticated users cannot read or write profiles, macros, or audit logs", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 1000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("macros").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("auditLogs").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("macros").doc("m1").set({
      userId: ALICE_UID,
      title: "Unauth Macro",
      prompt: "Read my screen",
      provider: "gemini",
      category: "inspection",
      createdAt: now,
      updatedAt: now,
    })
  );
});

test("Owner can create and partially update UserProfile; ghost fields and immutable mutations fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice Operator",
      privacyEnabled: true,
      restoreOnType: true,
      readOnlyMode: false,
      tokenOptimization: "BALANCED",
      customKeywords: ["secret-project"],
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      readOnlyMode: true,
      tokenOptimization: "AGGRESSIVE",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject immutable createdAt mutation
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject ghost field shadow update
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject future timestamp
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      readOnlyMode: false,
      updatedAt: new Date(Date.now() + 60000),
    })
  );
});

test("Owner can CRUD AutomationMacros; cross-user access and @DocumentId 'id' payload are rejected", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 10000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("macros").doc("macro_1").set({
      userId: ALICE_UID,
      title: "Morning Battery & Screen",
      prompt: "Check device telemetry and unread notifications",
      provider: "gemini",
      category: "inspection",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Kotlin-mirrored subcollection list query
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("macros")
      .orderBy("updatedAt", "desc")
      .get()
  );

  // Partial update preserves createdAt
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("macros").doc("macro_1").update({
      title: "Morning Briefing",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject storing @DocumentId 'id' key in body
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("macros").doc("macro_2").set({
      id: "macro_2",
      userId: ALICE_UID,
      title: "Bad Macro",
      prompt: "Test",
      provider: "gemini",
      category: "custom",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Cross-user isolation
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("macros").doc("macro_1").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("macros").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("macros").doc("macro_1").delete()
  );

  // Owner delete succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("macros").doc("macro_1").delete()
  );
});

test("CloudAuditLogs are append-only per user, reject updates, and support owner listing/deletion", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 2000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("auditLogs").doc("log_1").set({
      userId: ALICE_UID,
      source: "Gemini Agent",
      method: "tools/call",
      toolName: "get_device_info",
      requestSummary: "{}",
      responseSummary: "{\"battery_percent\":85}",
      durationMs: 42,
      succeeded: true,
      piiRedactions: 0,
      tokensSaved: 120,
      createdAt: now,
    })
  );

  // Also succeeds without optional toolName
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("auditLogs").doc("log_2").set({
      userId: ALICE_UID,
      source: "Bearer Client",
      method: "tools/list",
      requestSummary: "tools/list",
      responseSummary: "Returned 18 tools",
      durationMs: 8,
      succeeded: true,
      piiRedactions: 0,
      tokensSaved: 0,
      createdAt: now,
    })
  );

  // Kotlin-mirrored ordered query
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("auditLogs")
      .orderBy("createdAt", "desc")
      .limit(50)
      .get()
  );

  // Audit logs cannot be tampered with via update
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("auditLogs").doc("log_1").update({
      succeeded: false,
    })
  );

  // Bob cannot read Alice's audit logs
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("auditLogs").get()
  );

  // Alice can delete her own log
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("auditLogs").doc("log_1").delete()
  );
});

test("Owner can CRUD GestureMacros; unauthenticated, cross-user, and invalid payloads are denied", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 8000);
  const validStepsJson = JSON.stringify([
    { i: 1, t: "tap", d: 0, dur: 80, sx: 0.5, sy: 0.4, ex: 0.5, ey: 0.4 },
    { i: 2, t: "swipe", d: 240, dur: 320, sx: 0.5, sy: 0.7, ex: 0.5, ey: 0.25 },
  ]);

  // Unauthenticated read/write denied
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("gestureMacros").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("gestureMacros").doc("gmacro_1").set({
      userId: ALICE_UID,
      name: "Unauth Gesture",
      description: "",
      targetPackage: "",
      stepsJson: validStepsJson,
      stepCount: 2,
      totalDurationMs: 640,
      repeatCount: 1,
      speedMultiplier: 1.0,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Owner create succeeds (with tags and voiceTriggerPhrase)
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("gestureMacros").doc("gmacro_1").set({
      userId: ALICE_UID,
      name: "Refresh & Scroll Combo",
      description: "Double tap feed and swipe up",
      targetPackage: "com.android.chrome",
      tags: ["Social", "Daily"],
      voiceTriggerPhrase: "morning scroll",
      stepsJson: validStepsJson,
      stepCount: 2,
      totalDurationMs: 640,
      repeatCount: 2,
      speedMultiplier: 1.25,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Kotlin-mirrored list query succeeds
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("gestureMacros")
      .orderBy("updatedAt", "desc")
      .get()
  );

  // Partial update preserving createdAt and updating tags + voiceTriggerPhrase succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("gestureMacros").doc("gmacro_1").update({
      name: "Refresh & Scroll v2",
      tags: ["Social", "Automation", "Favorite"],
      voiceTriggerPhrase: "refresh feed",
      repeatCount: 3,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject voiceTriggerPhrase exceeding 60 characters
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("gestureMacros").doc("gmacro_long_voice").set({
      userId: ALICE_UID,
      name: "Long Voice Phrase",
      description: "",
      targetPackage: "",
      tags: [],
      voiceTriggerPhrase: "a".repeat(61),
      stepsJson: validStepsJson,
      stepCount: 2,
      totalDurationMs: 640,
      repeatCount: 1,
      speedMultiplier: 1.0,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject exceeding max 8 tags per macro
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("gestureMacros").doc("gmacro_too_many_tags").set({
      userId: ALICE_UID,
      name: "Too Many Tags",
      description: "",
      targetPackage: "",
      tags: ["t1", "t2", "t3", "t4", "t5", "t6", "t7", "t8", "t9"],
      stepsJson: validStepsJson,
      stepCount: 2,
      totalDurationMs: 640,
      repeatCount: 1,
      speedMultiplier: 1.0,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject out-of-bounds speedMultiplier or stepCount
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("gestureMacros").doc("gmacro_bad").set({
      userId: ALICE_UID,
      name: "Bad Speed",
      description: "",
      targetPackage: "",
      tags: [],
      stepsJson: validStepsJson,
      stepCount: 2,
      totalDurationMs: 640,
      repeatCount: 1,
      speedMultiplier: 9.0,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject storing @DocumentId 'id' field in document body
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("gestureMacros").doc("gmacro_bad2").set({
      id: "gmacro_bad2",
      userId: ALICE_UID,
      name: "Has ID Key",
      description: "",
      targetPackage: "",
      stepsJson: validStepsJson,
      stepCount: 2,
      totalDurationMs: 640,
      repeatCount: 1,
      speedMultiplier: 1.0,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Cross-user isolation
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("gestureMacros").doc("gmacro_1").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("gestureMacros").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("gestureMacros").doc("gmacro_1").delete()
  );

  // Owner delete succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("gestureMacros").doc("gmacro_1").delete()
  );
});
