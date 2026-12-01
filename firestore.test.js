const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_driver_1";
const BOB_UID = "bob_driver_2";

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

function validProfile(uid, ts) {
  return {
    userId: uid,
    driverName: "ApexRacer",
    selectedCarId: "apex_gt",
    credits: 1500,
    bestScore: 4200,
    topSpeedKmh: 245,
    totalDriftMeters: 850,
    totalCheckpoints: 12,
    graphicsMode: "BALANCED",
    languageCode: "en",
    unlockedCars: ["apex_gt", "volt_ev"],
    unlockedAchievements: ["first_ignition"],
    createdAt: ts,
    updatedAt: ts,
  };
}

function validLeaderboard(uid, ts) {
  return {
    userId: uid,
    driverName: "ApexRacer",
    carId: "apex_gt",
    bestScore: 4200,
    topSpeedKmh: 245,
    totalDriftMeters: 850,
    published: true,
    createdAt: ts,
    updatedAt: ts,
  };
}

function validSession(hostUid, ts) {
  return {
    hostId: hostUid,
    title: "Metro Alpha",
    district: "DOWNTOWN",
    active: true,
    maxPlayers: 16,
    createdAt: ts,
    updatedAt: ts,
  };
}

function validTelemetry(uid, ts) {
  return {
    userId: uid,
    driverName: "ApexRacer",
    carId: "apex_gt",
    posX: 14.5,
    posZ: -28.2,
    headingRad: 1.57,
    speedKmh: 168.0,
    callout: "Race Me!",
    sessionActive: true,
    createdAt: ts,
    updatedAt: ts,
  };
}

test("Unauthenticated users are denied across all collections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const past = new Date(Date.now() - 2000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).set(validProfile(ALICE_UID, past))
  );
  await assertFails(
    unauthDb.collection("leaderboards").where("published", "==", true).get()
  );
  await assertFails(
    unauthDb.collection("sessions").where("active", "==", true).get()
  );
});

test("UserProfile: owner create/update succeeds; cross-user, ghost key, and future timestamp fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 10000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set(validProfile(ALICE_UID, created))
  );

  // Owner partial update succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      credits: 2000,
      bestScore: 5100,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Cross-user read & write fail
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({
      credits: 999999,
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

  // Ghost field & @DocumentId 'id' field rejected on create
  await assertFails(
    bobDb.collection("users").doc(BOB_UID).set({
      ...validProfile(BOB_UID, created),
      id: BOB_UID,
    })
  );

  // Future timestamp rejected
  await assertFails(
    bobDb
      .collection("users")
      .doc(BOB_UID)
      .set(validProfile(BOB_UID, new Date(Date.now() + 60000)))
  );
});

test("Leaderboard: owner writes, filtered public query succeeds, unfiltered query & spoofing fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 10000);

  await assertSucceeds(
    aliceDb
      .collection("leaderboards")
      .doc(ALICE_UID)
      .set(validLeaderboard(ALICE_UID, created))
  );

  // Filtered query matching Kotlin LeaderboardRepository succeeds
  await assertSucceeds(
    bobDb.collection("leaderboards").where("published", "==", true).get()
  );

  // Unfiltered list query fails
  await assertFails(bobDb.collection("leaderboards").get());

  // Cross-user overwrite fails
  await assertFails(
    bobDb
      .collection("leaderboards")
      .doc(ALICE_UID)
      .update({ bestScore: 0, updatedAt: new Date(Date.now() - 1000) })
  );

  // Score out of bounds fails
  await assertFails(
    bobDb.collection("leaderboards").doc(BOB_UID).set({
      ...validLeaderboard(BOB_UID, created),
      topSpeedKmh: 9999,
    })
  );
});

test("Multiplayer sessions & player telemetry: active session join, sync, and isolation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const sessionId = "metro_district_alpha";

  // Orphaned player telemetry without parent active session fails
  await assertFails(
    aliceDb
      .collection("sessions")
      .doc("missing_session")
      .collection("players")
      .doc(ALICE_UID)
      .set(validTelemetry(ALICE_UID, created))
  );

  // Host creates active session
  await assertSucceeds(
    aliceDb.collection("sessions").doc(sessionId).set(validSession(ALICE_UID, created))
  );

  // Players join & sync own telemetry
  await assertSucceeds(
    aliceDb
      .collection("sessions")
      .doc(sessionId)
      .collection("players")
      .doc(ALICE_UID)
      .set(validTelemetry(ALICE_UID, created))
  );
  await assertSucceeds(
    bobDb
      .collection("sessions")
      .doc(sessionId)
      .collection("players")
      .doc(BOB_UID)
      .set(validTelemetry(BOB_UID, created))
  );

  // Bob updates his own telemetry
  await assertSucceeds(
    bobDb
      .collection("sessions")
      .doc(sessionId)
      .collection("players")
      .doc(BOB_UID)
      .update({
        posX: 42.0,
        posZ: -10.5,
        speedKmh: 195.0,
        updatedAt: new Date(Date.now() - 1000),
      })
  );

  // Bob cannot modify Alice's car telemetry
  await assertFails(
    bobDb
      .collection("sessions")
      .doc(sessionId)
      .collection("players")
      .doc(ALICE_UID)
      .update({
        posX: 0,
        updatedAt: new Date(Date.now() - 1000),
      })
  );

  // Filtered queries matching Kotlin MultiplayerRepository succeed
  await assertSucceeds(
    bobDb.collection("sessions").where("active", "==", true).get()
  );
  await assertSucceeds(
    aliceDb
      .collection("sessions")
      .doc(sessionId)
      .collection("players")
      .where("sessionActive", "==", true)
      .get()
  );

  // Unfiltered list on players fails
  await assertFails(
    aliceDb.collection("sessions").doc(sessionId).collection("players").get()
  );
});
