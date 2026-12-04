const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_jarvis_123";
const BOB_UID = "bob_jarvis_456";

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

test("Unauthenticated user cannot read or write any Jarvis collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const past = new Date(Date.now() - 2000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("messages").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("tasks").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("memories").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("routines").get());

  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("tasks").doc("t1").set({
      userId: ALICE_UID,
      title: "Intrusion",
      priority: "CRITICAL",
      completed: false,
      createdAt: past,
      updatedAt: past,
    })
  );
});

test("Messages: owner create, partial update, list, and security bounds", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 5000);

  // Valid create without optional actionTag/actionDetail
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("messages").doc("msg_1").set({
      userId: ALICE_UID,
      role: "user",
      text: "Run diagnostics on my local subnet.",
      hasAttachment: false,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Valid create with optional actionTag/actionDetail
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("messages").doc("msg_2").set({
      userId: ALICE_UID,
      role: "model",
      text: "Diagnostics complete, sir.",
      actionTag: "NET_AUDIT",
      actionDetail: "Scanned local gateway and ports",
      hasAttachment: false,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Valid partial update
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("messages").doc("msg_2").update({
      text: "Diagnostics complete. All systems nominal.",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // List own messages
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("messages").orderBy("createdAt").get()
  );

  // Reject extra @DocumentId 'id' or ghost field
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("messages").doc("msg_bad").set({
      id: "msg_bad",
      userId: ALICE_UID,
      role: "user",
      text: "Bad payload",
      hasAttachment: false,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Reject cross-user access
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("messages").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("messages").doc("msg_1").get());
});

test("Tasks: owner CRUD, immutable createdAt/userId, and invalid priority denial", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("tasks").doc("task_1").set({
      userId: ALICE_UID,
      title: "Configure local Ollama endpoint",
      notes: "Port 11434",
      priority: "CRITICAL",
      completed: false,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Partial update toggling completed
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("tasks").doc("task_1").update({
      completed: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject immutable createdAt modification
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("tasks").doc("task_1").update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject invalid priority enum
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("tasks").doc("task_2").set({
      userId: ALICE_UID,
      title: "Invalid",
      priority: "URGENT",
      completed: false,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Reject future timestamp
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("tasks").doc("task_future").set({
      userId: ALICE_UID,
      title: "Future",
      priority: "LOW",
      completed: false,
      createdAt: new Date(Date.now() + 60000),
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Cross-user update denied
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("tasks").doc("task_1").update({
      completed: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Memories: owner CRUD and category/shadow-update enforcement", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("memories").doc("mem_1").set({
      userId: ALICE_UID,
      category: "SYSTEM",
      content: "Primary workstation IP is 192.168.1.42",
      pinned: true,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("memories").doc("mem_1").update({
      pinned: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Shadow update ghost field rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("memories").doc("mem_1").update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("memories").get());
});

test("Routines: owner CRUD, bounded steps array, and runCount update", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("routines").doc("routine_1").set({
      userId: ALICE_UID,
      name: "Morning Protocol",
      triggerPhrase: "Good morning Jarvis",
      category: "BRIEFING",
      steps: [
        "Summarize active directives",
        "Check battery and network status",
        "Deliver voice briefing",
      ],
      runCount: 0,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("routines").doc("routine_1").update({
      runCount: 1,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject empty steps array
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("routines").doc("routine_bad").set({
      userId: ALICE_UID,
      name: "Empty",
      triggerPhrase: "Nothing",
      category: "CUSTOM",
      steps: [],
      runCount: 0,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("routines").doc("routine_1").delete());
});
