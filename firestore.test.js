const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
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

test("Unauthenticated users cannot read or write profiles, activities, or tracks", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("activities").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("tracks").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      preferredTheme: "CYBER_DARK",
      preferredLanguage: "Kotlin",
      defaultMusicStyle: "Synthwave",
      sidebarAutoFetch: true,
      immersiveWeb: false,
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("UserProfile: owner can create and partially update profile; ghost fields and immutable mutations fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice Cyber",
      email: "alice@example.com",
      preferredTheme: "CYBER_DARK",
      preferredLanguage: "Kotlin",
      defaultMusicStyle: "Synthwave",
      sidebarAutoFetch: true,
      immersiveWeb: false,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Partial update on mutable preferences succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      preferredLanguage: "TypeScript",
      jwtUsername: "alice_jwt",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Immutable createdAt mutation fails
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Ghost field injection fails
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Cross-user read/write fails
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({
      displayName: "Hijacked",
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("ProjectActivity: owner create and list succeed; extra id field, future timestamp, and cross-user access fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 2000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("activities").doc("act_1").set({
      userId: ALICE_UID,
      actionType: "DOC_FETCH",
      title: "Fetched JWT middleware docs",
      detail: "Retrieved HS256 verification example",
      topic: "auth_jwt_middleware.kt",
      createdAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("activities").get()
  );

  // Including @DocumentId 'id' fails
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("activities").doc("act_2").set({
      id: "act_2",
      userId: ALICE_UID,
      actionType: "FILE_EDIT",
      title: "Edited file",
      detail: "Details",
      topic: "main.kt",
      createdAt: created,
    })
  );

  // Tampered future timestamp fails
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("activities").doc("act_3").set({
      userId: ALICE_UID,
      actionType: "FILE_EDIT",
      title: "Future event",
      detail: "Details",
      topic: "main.kt",
      createdAt: new Date(Date.now() + 60000),
    })
  );

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("activities").get());
});

test("MusicTrack: owner create, list, and delete succeed; invalid bpm or cross-user read fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 2000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("tracks").doc("trk_1").set({
      userId: ALICE_UID,
      title: "Neon Terminal Pulse",
      category: "SOUNDTRACK",
      mood: "Cyberpunk Focus",
      prompt: "Futuristic dark synthwave coding soundtrack",
      bpm: 118,
      keySignature: "A Minor",
      instrumentPreset: "SYNTH_WAVE",
      melodyNotes: [69, 72, 76, 79, 76, 72, 69, 64],
      bassNotes: [45, 45, 48, 48, 52, 52, 43, 43],
      linerNotes: "Driving arpeggio over warm sub-bass.",
      createdAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("tracks").get()
  );

  // Invalid BPM fails
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("tracks").doc("trk_2").set({
      userId: ALICE_UID,
      title: "Too Fast",
      category: "JINGLE",
      mood: "Fast",
      prompt: "Too fast",
      bpm: 999,
      keySignature: "C Major",
      instrumentPreset: "CHIPTUNE",
      melodyNotes: [60, 64, 67],
      bassNotes: [36, 36, 43],
      linerNotes: "Invalid BPM test",
      createdAt: created,
    })
  );

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("tracks").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("tracks").doc("trk_1").delete());

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("tracks").doc("trk_1").delete()
  );
});

test("UserProfile: passkeysAuthEnabled and alwaysOnlineAccountServer partial updates succeed", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice Cyber",
      preferredTheme: "CYBER_DARK",
      preferredLanguage: "Kotlin",
      defaultMusicStyle: "Synthwave",
      sidebarAutoFetch: true,
      immersiveWeb: false,
      passkeysAuthEnabled: false,
      alwaysOnlineAccountServer: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      passkeysAuthEnabled: true,
      alwaysOnlineAccountServer: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      alwaysOnlineAccountServer: "invalid_bool",
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("RegisteredDevice: owner registers, updates firmware sync, lists, and deletes; ghost fields and cross-user access fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("devices").doc("dev_pixel_8").set({
      userId: ALICE_UID,
      deviceName: "Google Pixel 8 Pro",
      manufacturer: "Google",
      model: "Pixel 8 Pro",
      osVersion: "Android 15",
      sdkInt: 35,
      securityPatch: "2026-11-05",
      firmwareBuild: "AP4A.250205.002",
      appVersion: "1.0",
      syncStatus: "ONLINE_SYNCED",
      alwaysOnlineEnabled: true,
      biometricProtected: true,
      passkeysReady: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("devices").get()
  );

  // Firmware update preserves createdAt and updates only allowed mutable fields
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("devices").doc("dev_pixel_8").update({
      osVersion: "Android 16",
      sdkInt: 36,
      firmwareBuild: "BP2A.261205.001",
      syncStatus: "ONLINE_SYNCED",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Immutable createdAt mutation fails
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("devices").doc("dev_pixel_8").update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Invalid syncStatus fails
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("devices").doc("dev_pixel_8").update({
      syncStatus: "ADMIN_OVERRIDE",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Extra @DocumentId 'id' field on create fails
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("devices").doc("dev_extra_id").set({
      id: "dev_extra_id",
      userId: ALICE_UID,
      deviceName: "Extra ID Device",
      manufacturer: "Google",
      model: "Pixel 9",
      osVersion: "Android 16",
      sdkInt: 36,
      securityPatch: "2026-12-01",
      firmwareBuild: "BP2A.261205.002",
      appVersion: "1.0",
      syncStatus: "ONLINE_SYNCED",
      alwaysOnlineEnabled: true,
      biometricProtected: true,
      passkeysReady: false,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Cross-user read/write/delete rejected
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("devices").get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("devices").doc("dev_pixel_8").update({
      deviceName: "Hijacked Device",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("devices").doc("dev_pixel_8").delete()
  );

  // Owner delete succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("devices").doc("dev_pixel_8").delete()
  );
});

test("Hardened rules: user enumeration, immutable email, backdated updatedAt, and invalid IDs fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);
  const older = new Date(Date.now() - 10000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice Cyber",
      email: "alice@example.com",
      preferredTheme: "CYBER_DARK",
      preferredLanguage: "Kotlin",
      defaultMusicStyle: "Synthwave",
      sidebarAutoFetch: true,
      immersiveWeb: false,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Listing /users collection is explicitly denied to block enumeration
  await assertFails(aliceDb.collection("users").get());

  // Mutating email after profile creation fails
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      email: "spoofed@example.com",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Backdating updatedAt on UserProfile fails
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      preferredLanguage: "Rust",
      updatedAt: older,
    })
  );

  // Register device and reject backdated updatedAt
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("devices").doc("dev_mono_1").set({
      userId: ALICE_UID,
      deviceName: "Pixel 9",
      manufacturer: "Google",
      model: "Pixel 9",
      osVersion: "Android 16",
      sdkInt: 36,
      securityPatch: "2026-12-01",
      firmwareBuild: "BP2A.261205.001",
      appVersion: "1.0",
      syncStatus: "ONLINE_SYNCED",
      alwaysOnlineEnabled: true,
      biometricProtected: true,
      passkeysReady: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("devices").doc("dev_mono_1").update({
      firmwareBuild: "OLD.BUILD",
      updatedAt: older,
    })
  );

  // Invalid parent userId (poisoned ID) fails single-doc get/write
  const poisonedUid = "bad.user$id";
  const poisonedDb = testEnv.authenticatedContext(poisonedUid).firestore();
  await assertFails(poisonedDb.collection("users").doc(poisonedUid).get());
  await assertFails(
    poisonedDb.collection("users").doc(poisonedUid).collection("activities").doc("act_1").set({
      userId: poisonedUid,
      actionType: "FILE_EDIT",
      title: "Poisoned",
      detail: "Should fail",
      topic: "main.kt",
      createdAt: created,
    })
  );
});

test("Ordered and paginated queries succeed for owner and fail for other users", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const t1 = new Date(Date.now() - 4000);
  const t2 = new Date(Date.now() - 2000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("activities").doc("act_old").set({
      userId: ALICE_UID,
      actionType: "FILE_EDIT",
      title: "Older edit",
      detail: "First",
      topic: "main.kt",
      createdAt: t1,
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("activities").doc("act_new").set({
      userId: ALICE_UID,
      actionType: "DOC_FETCH",
      title: "Newer fetch",
      detail: "Second",
      topic: "auth.kt",
      createdAt: t2,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("activities")
      .orderBy("createdAt", "desc")
      .limit(50)
      .get()
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("tracks")
      .orderBy("createdAt", "desc")
      .limit(30)
      .get()
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("devices")
      .orderBy("updatedAt", "desc")
      .limit(25)
      .get()
  );

  // Cross-user ordered/limited queries fail
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("activities")
      .orderBy("createdAt", "desc")
      .limit(50)
      .get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("tracks")
      .orderBy("createdAt", "desc")
      .limit(30)
      .get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("devices")
      .orderBy("updatedAt", "desc")
      .limit(25)
      .get()
  );
});

test("Atomic WriteBatch operations succeed for owner and fail for other users", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 5000);
  const updated = new Date(Date.now() - 1000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice Cyber",
      preferredTheme: "CYBER_DARK",
      preferredLanguage: "Kotlin",
      defaultMusicStyle: "Synthwave",
      sidebarAutoFetch: true,
      immersiveWeb: false,
      passkeysAuthEnabled: false,
      alwaysOnlineAccountServer: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("devices").doc("dev_batch_1").set({
      userId: ALICE_UID,
      deviceName: "Pixel Fold",
      manufacturer: "Google",
      model: "Pixel Fold",
      osVersion: "Android 15",
      sdkInt: 35,
      securityPatch: "2026-11-05",
      firmwareBuild: "AP4A.250205.002",
      appVersion: "1.0",
      syncStatus: "ONLINE_SYNCED",
      alwaysOnlineEnabled: true,
      biometricProtected: true,
      passkeysReady: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Owner batch: update preferences + log activity
  const prefBatch = aliceDb.batch();
  prefBatch.update(aliceDb.collection("users").doc(ALICE_UID), {
    preferredTheme: "SYSTEM",
    updatedAt: updated,
  });
  prefBatch.set(
    aliceDb.collection("users").doc(ALICE_UID).collection("activities").doc("act_batch_pref"),
    {
      userId: ALICE_UID,
      actionType: "AUTH_EVENT",
      title: "Updated Profile Preferences",
      detail: "Theme=SYSTEM",
      topic: "User Preferences",
      createdAt: updated,
    }
  );
  await assertSucceeds(prefBatch.commit());

  // Owner batch: unregister device + log activity
  const devBatch = aliceDb.batch();
  devBatch.delete(aliceDb.collection("users").doc(ALICE_UID).collection("devices").doc("dev_batch_1"));
  devBatch.set(
    aliceDb.collection("users").doc(ALICE_UID).collection("activities").doc("act_batch_unreg"),
    {
      userId: ALICE_UID,
      actionType: "AUTH_EVENT",
      title: "Unregistered Device",
      detail: "Removed dev_batch_1",
      topic: "Registered Devices",
      createdAt: updated,
    }
  );
  await assertSucceeds(devBatch.commit());

  // Cross-user batch rejected
  const bobBatch = bobDb.batch();
  bobBatch.update(bobDb.collection("users").doc(ALICE_UID), {
    preferredTheme: "CYBER_LIGHT",
    updatedAt: updated,
  });
  bobBatch.set(
    bobDb.collection("users").doc(ALICE_UID).collection("activities").doc("act_bob_bad"),
    {
      userId: ALICE_UID,
      actionType: "AUTH_EVENT",
      title: "Hijack",
      detail: "Should fail",
      topic: "Security",
      createdAt: updated,
    }
  );
  await assertFails(bobBatch.commit());
});


