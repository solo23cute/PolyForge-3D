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

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function buildValidPart(overrides = {}) {
  return {
    name: "torso",
    shape: "box",
    px: 0.0,
    py: 0.8,
    pz: 0.0,
    rx: 0.0,
    ry: 0.0,
    rz: 0.0,
    sx: 0.9,
    sy: 1.1,
    sz: 0.55,
    colorHex: "#22D3EE",
    metallic: 0.35,
    roughness: 0.45,
    emissive: false,
    shaderStyle: "PBR_STANDARD",
    texturePattern: "SMOOTH",
    ...overrides,
  };
}

function buildValidModelPayload(uid, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    title: "Cyber Mech",
    description: "Articulated armored sci-fi mech unit",
    prompt: "Create a sleek cyber mech with cyan armor",
    category: "Character",
    detailLevel: "STYLIZED",
    primaryColorHex: "#22D3EE",
    vertexCount: 144,
    triangleCount: 120,
    partCount: 1,
    parts: [buildValidPart()],
    createdAt: now,
    updatedAt: now,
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

test("Unauthenticated user: cannot list, get, create, update, or delete models", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore()
      .collection("users").doc(ALICE_UID)
      .collection("models").doc("model_1")
      .set(buildValidModelPayload(ALICE_UID));
  });

  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("models").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("models").doc("model_1").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("models").doc("model_2")
      .set(buildValidModelPayload(ALICE_UID))
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("models").doc("model_1")
      .update({ primaryColorHex: "#FF0000", updatedAt: new Date(Date.now() - 500) })
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("models").doc("model_1").delete()
  );
});

test("Owner: create, query, material partial update, and delete succeed", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const modelsCol = aliceDb.collection("users").doc(ALICE_UID).collection("models");

  // Empty list query succeeds without undefined existing() property errors
  await assertSucceeds(modelsCol.orderBy("updatedAt", "desc").get());

  // Create mirrors Kotlin FirestoreModelRepository createModel payload (no 'id' field)
  await assertSucceeds(modelsCol.doc("model_abc").set(buildValidModelPayload(ALICE_UID)));

  // List query matching Kotlin repository .snapshots() query succeeds
  const listSnap = await assertSucceeds(modelsCol.orderBy("updatedAt", "desc").get());
  if (listSnap.size !== 1) {
    throw new Error(`Expected 1 model, got ${listSnap.size}`);
  }

  // Partial material customization update mirrors Kotlin updateModelMaterials
  await assertSucceeds(
    modelsCol.doc("model_abc").update({
      parts: [
        buildValidPart({
          colorHex: "#F59E0B",
          shaderStyle: "CHROME_MIRROR",
          texturePattern: "BRUSHED_METAL",
          metallic: 0.96,
          roughness: 0.16,
        }),
      ],
      primaryColorHex: "#F59E0B",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  await assertSucceeds(modelsCol.doc("model_abc").delete());
});

test("Cross-user isolation: Bob cannot read, list, create, update, or delete Alice's models", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore()
      .collection("users").doc(ALICE_UID)
      .collection("models").doc("alice_model")
      .set(buildValidModelPayload(ALICE_UID));
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const aliceModelsCol = bobDb.collection("users").doc(ALICE_UID).collection("models");

  await assertFails(aliceModelsCol.get());
  await assertFails(aliceModelsCol.doc("alice_model").get());
  await assertFails(aliceModelsCol.doc("bob_spoof").set(buildValidModelPayload(BOB_UID)));
  await assertFails(
    aliceModelsCol.doc("alice_model").update({
      primaryColorHex: "#EF4444",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(aliceModelsCol.doc("alice_model").delete());
});

test("Security invariants: reject @DocumentId 'id', ghost fields, immutable mutation, future timestamp, and invalid bounds", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const modelsCol = aliceDb.collection("users").doc(ALICE_UID).collection("models");

  // 1. Reject explicit 'id' field (protects @DocumentId deserialization)
  await assertFails(
    modelsCol.doc("model_with_id").set(buildValidModelPayload(ALICE_UID, { id: "model_with_id" }))
  );

  // 2. Reject ghost field on create
  await assertFails(
    modelsCol.doc("model_ghost").set(buildValidModelPayload(ALICE_UID, { isAdmin: true }))
  );

  // 3. Reject mismatched userId on create
  await assertFails(
    modelsCol.doc("model_spoof_uid").set(buildValidModelPayload(BOB_UID))
  );

  // 4. Reject future timestamp
  await assertFails(
    modelsCol.doc("model_future").set(
      buildValidModelPayload(ALICE_UID, {
        createdAt: new Date(Date.now() + 60000),
        updatedAt: new Date(Date.now() + 60000),
      })
    )
  );

  // 5. Reject invalid detailLevel enum or empty parts list
  await assertFails(
    modelsCol.doc("model_bad_enum").set(buildValidModelPayload(ALICE_UID, { detailLevel: "ULTRA_8K" }))
  );
  await assertFails(
    modelsCol.doc("model_empty_parts").set(buildValidModelPayload(ALICE_UID, { parts: [], partCount: 0 }))
  );

  // Seed valid doc for update invariant tests
  await assertSucceeds(modelsCol.doc("model_immortal").set(buildValidModelPayload(ALICE_UID)));

  // 6. Reject mutating createdAt on update
  await assertFails(
    modelsCol.doc("model_immortal").update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // 7. Reject mutating unallowlisted field (e.g. prompt) or ghost field on update
  await assertFails(
    modelsCol.doc("model_immortal").update({
      prompt: "Modified prompt",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    modelsCol.doc("model_immortal").update({
      primaryColorHex: "#FFFFFF",
      extraField: "hack",
      updatedAt: new Date(Date.now() - 500),
    })
  );
});
