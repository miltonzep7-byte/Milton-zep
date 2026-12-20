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

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validRecipePayload(uid, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    title: "Tacos de Birria Crujientes",
    summary: "Tacos jugosos con consomé especiado extraídos de video.",
    sourcePlatform: "TIKTOK",
    sourceUrl: "https://www.tiktok.com/@cocina/video/1234567890",
    category: "Comidas",
    prepTimeMinutes: 20,
    cookTimeMinutes: 90,
    servings: 4,
    difficulty: "Media",
    ingredients: ["500 g de carne de res", "3 chiles guajillo", "8 tortillas de maíz"],
    steps: ["Hervir los chiles", "Cocinar la carne en la salsa", "Dorar las tortillas"],
    tips: "Sirve con cebolla y cilantro fresco.",
    authorHandle: "@cocina",
    favorite: false,
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

function validCategoryPayload(uid, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    name: "Antojitos",
    iconKey: "local_fire_department",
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

test("Unauthenticated users cannot read or write recipes or categories", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/recipes`).get());
  await assertFails(
    unauthDb
      .collection(`users/${ALICE_UID}/recipes`)
      .doc("r1")
      .set(validRecipePayload(ALICE_UID))
  );
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/categories`).get());
  await assertFails(
    unauthDb
      .collection(`users/${ALICE_UID}/categories`)
      .doc("c1")
      .set(validCategoryPayload(ALICE_UID))
  );
});

test("Owner can list empty subcollections, create, toggle favorite, update, and delete recipes", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const recipesCol = aliceDb.collection(`users/${ALICE_UID}/recipes`);

  // Empty collection list succeeds without inspecting existing()
  await assertSucceeds(recipesCol.get());

  // Valid create succeeds
  await assertSucceeds(recipesCol.doc("recipe_1").set(validRecipePayload(ALICE_UID)));

  // Favorite toggle partial update succeeds
  await assertSucceeds(
    recipesCol.doc("recipe_1").update({
      favorite: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Full edit preserving createdAt succeeds
  await assertSucceeds(
    recipesCol.doc("recipe_1").update({
      title: "Tacos de Birria Estilo Jalisco",
      servings: 6,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Rejects immutable createdAt mutation
  await assertFails(
    recipesCol.doc("recipe_1").update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Rejects ghost field injection
  await assertFails(
    recipesCol.doc("recipe_2").set(validRecipePayload(ALICE_UID, { isAdmin: true }))
  );

  // Rejects explicit @DocumentId key 'id'
  await assertFails(
    recipesCol.doc("recipe_3").set(validRecipePayload(ALICE_UID, { id: "recipe_3" }))
  );

  // Rejects invalid platform enum
  await assertFails(
    recipesCol.doc("recipe_4").set(validRecipePayload(ALICE_UID, { sourcePlatform: "YOUTUBE" }))
  );

  // Rejects future timestamp
  await assertFails(
    recipesCol.doc("recipe_5").set(
      validRecipePayload(ALICE_UID, { createdAt: new Date(Date.now() + 120000) })
    )
  );

  // Delete succeeds
  await assertSucceeds(recipesCol.doc("recipe_1").delete());
});

test("Cross-user access to recipes and categories is denied", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db
      .collection(`users/${BOB_UID}/recipes`)
      .doc("bob_recipe")
      .set(validRecipePayload(BOB_UID));
    await db
      .collection(`users/${BOB_UID}/categories`)
      .doc("bob_cat")
      .set(validCategoryPayload(BOB_UID));
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(
    aliceDb.collection(`users/${BOB_UID}/recipes`).doc("bob_recipe").get()
  );
  await assertFails(aliceDb.collection(`users/${BOB_UID}/recipes`).get());
  await assertFails(
    aliceDb
      .collection(`users/${BOB_UID}/recipes`)
      .doc("bob_recipe")
      .update({ favorite: true, updatedAt: new Date(Date.now() - 500) })
  );
  await assertFails(
    aliceDb.collection(`users/${BOB_UID}/categories`).doc("bob_cat").delete()
  );
});

test("Owner can manage custom categories with strict bounds", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const catCol = aliceDb.collection(`users/${ALICE_UID}/categories`);

  await assertSucceeds(catCol.get());
  await assertSucceeds(catCol.doc("cat_1").set(validCategoryPayload(ALICE_UID)));
  await assertSucceeds(
    catCol.doc("cat_1").update({
      name: "Antojitos Mexicanos",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    catCol.doc("cat_2").set(validCategoryPayload(ALICE_UID, { name: "" }))
  );
  await assertFails(
    catCol.doc("cat_3").set(validCategoryPayload(ALICE_UID, { userId: BOB_UID }))
  );
  await assertSucceeds(catCol.doc("cat_1").delete());
});
