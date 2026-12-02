const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_101";
const BOB_UID = "bob_uid_202";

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

test("Unauthenticated user: denied read and write across all collections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const past = new Date(Date.now() - 2000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("jobs").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("jobs").doc("job_1").set({
      userId: ALICE_UID,
      title: "Test PDF",
      sourceType: "PDF",
      sourceMimeType: "application/pdf",
      fileSizeBytes: 1024,
      totalPages: 1,
      processedPages: 0,
      failedPages: 0,
      status: "QUEUED",
      detectedLanguages: ["ar"],
      averageConfidence: 0.0,
      reviewItemCount: 0,
      localFolderId: "folder_1",
      createdAt: past,
      updatedAt: past,
    })
  );
});

test("UserProfile: owner can create and update valid profile; cross-user and ghost fields fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const past = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      autoDeskew: true,
      autoEnhance: true,
      handwritingMode: false,
      parallelPages: 3,
      defaultExportFormat: "DOCX",
      preferredLanguages: ["ar", "en"],
      createdAt: past,
      updatedAt: past,
    })
  );

  // Partial update succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      handwritingMode: true,
      parallelPages: 2,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Cross-user read/write fails
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({
      displayName: "Hijacked",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Ghost field & invalid parallelPages fail
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      parallelPages: 10,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("ConversionJobs & ReconstructedPages: owner create/update/list succeed; @DocumentId id & cross-user fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 10000);

  // Valid job create (matches Kotlin toCreateMap without @DocumentId `id`)
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("jobs").doc("job_100").set({
      userId: ALICE_UID,
      title: "Scanned Arabic Book",
      sourceType: "PDF",
      sourceMimeType: "application/pdf",
      fileSizeBytes: 204800,
      totalPages: 12,
      processedPages: 0,
      failedPages: 0,
      status: "QUEUED",
      detectedLanguages: [],
      averageConfidence: 0.0,
      reviewItemCount: 0,
      localFolderId: "job_100",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Owner list on empty & populated subcollection succeeds
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("jobs").get());

  // Partial update on job succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("jobs").doc("job_100").update({
      processedPages: 5,
      status: "PROCESSING",
      detectedLanguages: ["ar", "en"],
      averageConfidence: 94.5,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject @DocumentId `id` field inside payload
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("jobs").doc("job_bad").set({
      id: "job_bad",
      userId: ALICE_UID,
      title: "Bad Doc",
      sourceType: "PDF",
      sourceMimeType: "application/pdf",
      fileSizeBytes: 100,
      totalPages: 1,
      processedPages: 0,
      failedPages: 0,
      status: "QUEUED",
      detectedLanguages: [],
      averageConfidence: 0.0,
      reviewItemCount: 0,
      localFolderId: "job_bad",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject createdAt tampering
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("jobs").doc("job_100").update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Valid ReconstructedPage create & edit
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("jobs")
      .doc("job_100")
      .collection("pages")
      .doc("page_0")
      .set({
        userId: ALICE_UID,
        jobId: "job_100",
        pageIndex: 0,
        status: "COMPLETED",
        detectedLanguage: "ar",
        rtlLayout: true,
        orientationDegrees: 0,
        skewAngleDegrees: -1.2,
        confidencePercent: 96.4,
        hasHandwriting: false,
        headerText: "الفصل الأول",
        pageNumberText: "1",
        originalImageFile: "orig_0.png",
        enhancedImageFile: "enh_0.png",
        blocks: [
          {
            blockId: "b1",
            blockType: "HEADING_1",
            text: "مقدمة في الذكاء الاصطناعي",
            alignment: "START",
            rtl: true,
            fontScale: 1.5,
            textColorHex: "#0F172A",
            confidence: 98.0,
            bboxTop: 50,
            bboxLeft: 100,
            bboxBottom: 120,
            bboxRight: 900,
            tableRows: [],
            chartSeriesTitle: "",
            imageCropFile: "",
            needsReview: false,
            reviewReason: "",
          },
        ],
        uncertainTokens: [],
        lostElements: [],
        createdAt: created,
        updatedAt: created,
      })
  );

  // Cross-user cannot read or write pages
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("jobs")
      .doc("job_100")
      .collection("pages")
      .get()
  );
});

test("History: owner can create and list immutable audit logs; update is denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 2000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("history").doc("hist_1").set({
      userId: ALICE_UID,
      jobId: "job_100",
      jobTitle: "Scanned Arabic Book",
      action: "EXPORTED",
      pageCount: 12,
      averageConfidence: 95.8,
      exportFormat: "DOCX",
      exportedFileName: "Scanned_Arabic_Book.docx",
      createdAt: created,
    })
  );

  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("history").get());

  // Audit log updates must fail
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("history").doc("hist_1").update({
      exportFormat: "XLSX",
    })
  );
});
