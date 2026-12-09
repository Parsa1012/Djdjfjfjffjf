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

function validNotePayload(uid, now) {
  return {
    userId: uid,
    title: "فصل اول: ترمودینامیک آماری",
    subject: "فیزیک",
    folderName: "فیزیک پیشرفته",
    sourceType: "PDF",
    summaryText: "خلاصه قوانین ترمودینامیک و آنتروپی.",
    keyPoints: ["قانون اول بقای انرژی", "آنتروپی سیستم منزوی کاهش نمی‌یابد"],
    glossaryItems: [{ term: "آنثالپی", definition: "مجموع انرژی درونی و حاصل‌ضرب فشار در حجم" }],
    imageEntries: [{ id: "img_1", localPath: "images/sample.png", caption: "چرخه کارنو", kind: "GENERATED" }],
    createdAt: now,
    updatedAt: now,
  };
}

function validTablePayload(uid, noteId, now) {
  return {
    userId: uid,
    noteId,
    title: "مقایسه فرآیندهای ترمودینامیکی",
    tableType: "COMPARISON",
    headers: ["فرآیند", "کمیت ثابت", "کار انجام‌شده"],
    rows: [
      { cells: ["هم‌دما", "دما (T)", "nRT ln(V2/V1)"] },
      { cells: ["هم‌حجم", "حجم (V)", "صفر"] },
    ],
    createdAt: now,
    updatedAt: now,
  };
}

function validPdfPayload(uid, now) {
  return {
    userId: uid,
    displayName: "جزوه_ترمودینامیک_فشرده.pdf",
    folderName: "فیزیک",
    localPath: "pdfs/thermo_compressed.pdf",
    pageCount: 12,
    sizeBytes: 420000,
    originalSizeBytes: 1850000,
    operationKind: "COMPRESSED",
    createdAt: now,
    updatedAt: now,
  };
}

test("Unauthenticated user cannot read or write any collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const past = new Date(Date.now() - 2000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("studyNotes").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("studyNotes").doc("note_1").set(validNotePayload(ALICE_UID, past))
  );
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("pdfDocuments").get());
});

test("Owner can create, update, move folder, and delete studyNotes and tables", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const past = new Date(Date.now() - 5000);

  const noteRef = aliceDb.collection("users").doc(ALICE_UID).collection("studyNotes").doc("note_1");
  await assertSucceeds(noteRef.set(validNotePayload(ALICE_UID, past)));

  const tableRef = noteRef.collection("tables").doc("table_1");
  await assertSucceeds(tableRef.set(validTablePayload(ALICE_UID, "note_1", past)));

  // Move folder update
  await assertSucceeds(noteRef.update({
    folderName: "فصل امتحان",
    updatedAt: new Date(Date.now() - 1000),
  }));

  // Update learning table
  await assertSucceeds(tableRef.update({
    title: "جدول اصلاح‌شده فرآیندها",
    updatedAt: new Date(Date.now() - 500),
  }));

  // Reject ghost field / shadow update
  await assertFails(noteRef.update({
    isAdmin: true,
    updatedAt: new Date(Date.now() - 500),
  }));

  // Reject immutable createdAt mutation
  await assertFails(noteRef.update({
    createdAt: new Date(Date.now() - 100),
    updatedAt: new Date(Date.now() - 100),
  }));

  // Reject orphan table without existing parent note
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("studyNotes").doc("missing_note")
      .collection("tables").doc("t_orphan").set(validTablePayload(ALICE_UID, "missing_note", past))
  );
});

test("Owner can create, move folder, and list pdfDocuments", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const past = new Date(Date.now() - 4000);

  const pdfRef = aliceDb.collection("users").doc(ALICE_UID).collection("pdfDocuments").doc("pdf_1");
  await assertSucceeds(pdfRef.set(validPdfPayload(ALICE_UID, past)));
  await assertSucceeds(pdfRef.update({
    folderName: "آرشیو مرتب‌شده",
    updatedAt: new Date(Date.now() - 1000),
  }));
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("pdfDocuments").get());
});

test("Cross-user access and future timestamps are denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const past = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("studyNotes").doc("note_alice").set(validNotePayload(ALICE_UID, past))
  );

  // Bob cannot read, list, or write Alice's notes or PDFs
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("studyNotes").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("studyNotes").doc("note_alice").get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("studyNotes").doc("note_alice").update({
      title: "Hijacked",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Future timestamp rejected
  const future = new Date(Date.now() + 60000);
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("studyNotes").doc("note_future").set(validNotePayload(ALICE_UID, future))
  );

  // Extra @DocumentId `id` field rejected
  const payloadWithId = { ...validNotePayload(ALICE_UID, past), id: "note_bad" };
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("studyNotes").doc("note_bad").set(payloadWithId)
  );
});
