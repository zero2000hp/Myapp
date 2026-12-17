const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_renal_123";
const BOB_UID = "bob_renal_456";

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

// 1. Unauthenticated access denied across all collections
test("Unauthenticated user cannot read or write any collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 1000);

  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("profile").doc("current").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("fridge_items").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("weekly_plans").doc("active").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("water_logs").doc("2026-12-16").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("reminders").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("fridge_items").doc("item_1").set({
      userId: ALICE_UID,
      name: "Bí đao",
      category: "vegetable",
      quantityText: "1 quả",
      createdAt: now,
      updatedAt: now,
    })
  );
});

// 2. PatientProfile create, partial update, immutable checks & shadow field rejection
test("Owner can create and update PatientProfile; invalid/ghost fields and cross-user fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 10000);

  const profileRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("profile")
    .doc("current");

  await assertSucceeds(
    profileRef.set({
      userId: ALICE_UID,
      patientName: "Bác Minh",
      age: 68,
      weightKg: 54.5,
      urea: 10.2,
      creatinine: 175.0,
      egfr: 38.0,
      urineOutputMl: 1100,
      edemaPresent: false,
      waterTargetMl: 1500,
      extraLargeFont: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Partial font toggle update succeeds
  await assertSucceeds(
    profileRef.update({
      extraLargeFont: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject immutable createdAt mutation
  await assertFails(
    profileRef.update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject shadow/ghost field
  await assertFails(
    profileRef.update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject future timestamp
  await assertFails(
    profileRef.update({
      extraLargeFont: true,
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Cross-user read & write denied
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("profile").doc("current").get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("profile")
      .doc("current")
      .update({ patientName: "Hijacked", updatedAt: new Date(Date.now() - 500) })
  );
});

// 3. FridgeItems CRUD, list on empty collection, invalid category & @DocumentId 'id' rejection
test("Owner can list, create, update, delete FridgeItems; invalid payloads rejected", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 10000);

  // List empty subcollection succeeds for owner, fails for other user
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("fridge_items").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("fridge_items").get()
  );

  const itemRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("fridge_items")
    .doc("item_1");

  await assertSucceeds(
    itemRef.set({
      userId: ALICE_UID,
      name: "Cá lóc phi lê",
      category: "protein",
      quantityText: "300g",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject invalid category
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("fridge_items")
      .doc("item_bad_cat")
      .set({
        userId: ALICE_UID,
        name: "Bí đao",
        category: "unknown_cat",
        quantityText: "1 quả",
        createdAt: created,
        updatedAt: created,
      })
  );

  // Reject redundant @DocumentId `id` field inside body
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("fridge_items")
      .doc("item_with_id")
      .set({
        id: "item_with_id",
        userId: ALICE_UID,
        name: "Bầu",
        category: "vegetable",
        quantityText: "1 quả",
        createdAt: created,
        updatedAt: created,
      })
  );

  await assertSucceeds(itemRef.delete());
});

// 4. WeeklyMealPlan create, step tick update, full plan replacement
test("Owner can save WeeklyMealPlan and update completed cooking steps", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const planRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("weekly_plans")
    .doc("active");

  const sampleDay = {
    dayIndex: 0,
    dayName: "Thứ Hai",
    totalProteinG: 38,
    totalCalories: 1650,
    meals: [
      {
        mealId: "m0",
        mealType: "Bữa trưa",
        mealTimeLabel: "11:30",
        dishName: "Cá lóc hấp gừng + Bí đao luộc",
        portionSummary: "70g cá, 100g bí đao, 2 lưng bát cơm",
        cookMinutes: 15,
        kidneyNote: "Nêm nhạt, bỏ nước luộc bí đao đầu tiên",
        ingredients: ["Cá lóc phi lê 70g", "Bí đao 100g"],
        steps: [
          { stepIndex: 1, instruction: "Rửa cá sạch, ướp gừng 3 phút", durationMinutes: 3 },
          { stepIndex: 2, instruction: "Hấp cá chín mềm trong 10 phút", durationMinutes: 10 },
        ],
      },
    ],
  };

  await assertSucceeds(
    planRef.set({
      userId: ALICE_UID,
      weekLabel: "Tuần 16/12 - 22/12",
      ckdStageLabel: "Suy thận giai đoạn 3b",
      fridgeSummary: "Cá lóc, bí đao, thịt heo nạc",
      nutritionNote: "Ưu tiên luộc hấp nhanh, ăn nhạt dưới 4g muối/ngày.",
      days: [sampleDay],
      completedStepKeys: [],
      completedMealKeys: [],
      createdAt: created,
      updatedAt: created,
    })
  );

  // Tick cooking step succeeds
  await assertSucceeds(
    planRef.update({
      completedStepKeys: ["d0_m0_s1"],
      completedMealKeys: [],
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject empty days list
  await assertFails(
    planRef.update({
      weekLabel: "Empty",
      ckdStageLabel: "Độ 3",
      fridgeSummary: "",
      nutritionNote: "",
      days: [],
      completedStepKeys: [],
      completedMealKeys: [],
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

// 5. WaterDayLog & ReminderSchedule CRUD + bounds validation
test("Owner can manage WaterDayLog and ReminderSchedule; out-of-range values fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);

  const waterRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("water_logs")
    .doc("2026-12-16");

  await assertSucceeds(
    waterRef.set({
      userId: ALICE_UID,
      dateKey: "2026-12-16",
      targetMl: 1500,
      consumedMl: 250,
      completedSlotIds: ["water_1"],
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    waterRef.update({
      targetMl: 1500,
      consumedMl: 500,
      completedSlotIds: ["water_1", "water_2"],
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  const remRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("reminders")
    .doc("water_1");

  await assertSucceeds(
    remRef.set({
      userId: ALICE_UID,
      title: "Uống nước buổi sáng",
      reminderType: "water",
      hour: 7,
      minute: 0,
      amountMl: 250,
      enabled: true,
      sortOrder: 10,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    remRef.update({
      enabled: false,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Invalid hour (25) must be rejected
  await assertFails(
    remRef.update({
      title: "Giờ sai",
      reminderType: "water",
      hour: 25,
      minute: 0,
      amountMl: 250,
      enabled: true,
      sortOrder: 10,
      updatedAt: new Date(Date.now() - 500),
    })
  );
});
