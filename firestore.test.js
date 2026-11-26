const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");
const serverTimestamp = () => new Date(Date.now() - 1000);

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_editor_01";
const BOB_UID = "bob_collab_02";
const CHARLIE_UID = "charlie_intruder_03";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validProjectPayload(ownerId, overrides = {}) {
  return {
    ownerId,
    collaboratorIds: [ownerId],
    inviteCode: "BKHR4K",
    title: "Film Layar Lebar 4K",
    projectType: "video",
    templateId: "tpl_cinema",
    aspectRatio: "16:9",
    exportResolution: "4K",
    stabilizerEnabled: true,
    stabilizerStrength: 0.75,
    cinemaEffect: "anamorphic_letterbox",
    colorFilter: "teal_orange",
    transitionStyle: "crossfade",
    musicTrackId: "cinema_horizon",
    musicVolume: 0.65,
    beatSyncEnabled: true,
    watermarkEnabled: true,
    watermarkText: "Bukhori Studio",
    watermarkPosition: "bottom_right",
    clips: [],
    voiceovers: [],
    updatedBy: ownerId,
    updatedByName: "Alice",
    lastSyncAction: "Proyek dibuat",
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
    ...overrides,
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

test("Unauthenticated user: cannot read or list projects or users", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("projects").where("collaboratorIds", "array-contains", ALICE_UID).get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("project_invites").doc("BKHR4K").get());
});

test("User profile: owner can create and read, cross-user read/write fails", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice Bukhori",
      email: "alice@example.com",
      darkMode: true,
      defaultResolution: "4K",
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    })
  );

  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({
      displayName: "Hacked",
      updatedAt: serverTimestamp(),
    })
  );
});

test("Projects: owner can create, query with collaboratorIds filter, and update; unfiltered list fails", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();

  await assertSucceeds(
    aliceDb.collection("projects").doc("proj_1").set(validProjectPayload(ALICE_UID))
  );

  await assertSucceeds(
    aliceDb.collection("projects").where("collaboratorIds", "array-contains", ALICE_UID).get()
  );

  // Rules are not filters: unfiltered query must fail
  await assertFails(aliceDb.collection("projects").get());

  // Shadow update with ghost field must fail
  await assertFails(
    aliceDb.collection("projects").doc("proj_1").update({
      isAdminVerified: true,
      updatedBy: ALICE_UID,
      updatedAt: serverTimestamp(),
    })
  );
});

test("Projects: cross-user isolation blocks non-collaborator, allows invited collaborator", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();

  await assertSucceeds(
    aliceDb.collection("projects").doc("proj_collab").set(validProjectPayload(ALICE_UID))
  );

  // Charlie cannot read or delete Alice's project
  await assertFails(charlieDb.collection("projects").doc("proj_collab").get());
  await assertFails(charlieDb.collection("projects").doc("proj_collab").delete());

  // Alice creates invite
  await assertSucceeds(
    aliceDb.collection("project_invites").doc("BKHR4K").set({
      inviteCode: "BKHR4K",
      projectId: "proj_collab",
      ownerId: ALICE_UID,
      projectTitle: "Film Layar Lebar 4K",
      createdAt: serverTimestamp(),
    })
  );

  // Bob looks up invite by ID (list is forbidden)
  await assertSucceeds(bobDb.collection("project_invites").doc("BKHR4K").get());
  await assertFails(bobDb.collection("project_invites").get());

  // Bob joins project using collaboratorIds update
  await assertSucceeds(
    bobDb.collection("projects").doc("proj_collab").update({
      collaboratorIds: [ALICE_UID, BOB_UID],
      updatedBy: BOB_UID,
      updatedByName: "Bob",
      lastSyncAction: "Bob bergabung sebagai kolaborator",
      updatedAt: serverTimestamp(),
    })
  );

  // Now Bob can read & edit timeline voiceovers, but cannot delete project
  await assertSucceeds(bobDb.collection("projects").doc("proj_collab").get());
  await assertSucceeds(
    bobDb.collection("projects").doc("proj_collab").update({
      voiceovers: [
        {
          id: "vo_1",
          title: "Narasi Pembuka",
          localPath: "/cache/vo_1.wav",
          timelineOffsetMs: 0,
          durationMs: 4200,
          noiseReductionLevel: "studio_clean",
          gain: 1.0,
        },
      ],
      updatedBy: BOB_UID,
      updatedByName: "Bob",
      lastSyncAction: "Menambahkan rekaman voiceover",
      updatedAt: serverTimestamp(),
    })
  );
  await assertFails(bobDb.collection("projects").doc("proj_collab").delete());
});
