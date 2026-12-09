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

test("Unauthenticated user: denied read/write on settings, projects, and files", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("projects").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("settings").doc("preferences").set({
      userId: ALICE_UID,
      fontSizeSp: 14,
      tabWidth: 4,
      softWrap: false,
      showLineNumbers: true,
      autoIndent: true,
      autoCloseBrackets: true,
      formatOnSave: false,
      realTimeLinting: true,
      ligaturesEnabled: true,
      autoInstallMissingImports: false,
      toolbarKeyIds: ["tab", "parens"],
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Authenticated owner: valid settings create, partial update, and ghost field rejection", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = new Date(Date.now() - 5000);
  const ref = aliceDb.collection("users").doc(ALICE_UID).collection("settings").doc("preferences");

  await assertSucceeds(
    ref.set({
      userId: ALICE_UID,
      fontSizeSp: 14,
      tabWidth: 4,
      softWrap: false,
      showLineNumbers: true,
      autoIndent: true,
      autoCloseBrackets: true,
      formatOnSave: false,
      realTimeLinting: true,
      ligaturesEnabled: true,
      autoInstallMissingImports: false,
      toolbarKeyIds: ["tab", "parens", "brackets"],
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    ref.update({
      fontSizeSp: 16,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertFails(
    ref.update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  await assertFails(
    ref.update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Authenticated owner: valid project + child file create, partial update, and cross-user isolation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 10000);

  const projectRef = aliceDb.collection("users").doc(ALICE_UID).collection("projects").doc("pyslate_starter");
  await assertSucceeds(
    projectRef.set({
      userId: ALICE_UID,
      name: "pyslate_starter",
      pythonVersion: "3.13.2",
      gitRemoteUrl: "",
      fileCount: 2,
      createdAt: created,
      updatedAt: created,
    })
  );

  const fileRef = projectRef.collection("files").doc("main_py");
  await assertSucceeds(
    fileRef.set({
      userId: ALICE_UID,
      projectId: "pyslate_starter",
      relativePath: "main.py",
      content: "print('hello pyslate')",
      sha256Hash: "abc123",
      isManifest: false,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Partial update on file succeeds
  await assertSucceeds(
    fileRef.update({
      content: "print('updated')",
      sha256Hash: "def456",
      isManifest: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Orphaned file write without parent project fails
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("projects").doc("missing_proj").collection("files").doc("a_py").set({
      userId: ALICE_UID,
      projectId: "missing_proj",
      relativePath: "a.py",
      content: "x = 1",
      sha256Hash: "hash1",
      isManifest: false,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Cross-user read/write denied
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("projects").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("projects").doc("pyslate_starter").collection("files").doc("main_py").get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("projects").doc("pyslate_starter").update({
      name: "hijacked",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Future timestamp rejected
  await assertFails(
    projectRef.update({
      name: "future",
      updatedAt: new Date(Date.now() + 120000),
    })
  );
});
