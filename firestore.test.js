const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_user_001";
const BOB_UID = "bob_user_002";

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

function buildValidProfile(uid) {
  const ts = new Date(Date.now() - 2000);
  return {
    userId: uid,
    displayName: "Alice",
    email: "alice@example.com",
    onboardingCompleted: true,
    preferredAcceleration: "VULKAN_GPU",
    e2eeFingerprint: "AB12:CD34:EF56:7890",
    createdAt: ts,
    updatedAt: ts,
  };
}

function buildValidPersona(uid) {
  const ts = new Date(Date.now() - 2000);
  return {
    userId: uid,
    name: "Maya",
    gender: "Female",
    age: 24,
    bio: "Warm creative conversationalist",
    systemTrait: "Empathetic, witty, bilingual Hindi-English",
    avatarKey: "maya",
    accentHex: "#008069",
    modelEngine: "GEMINI_CLOUD",
    modelId: "gemini-3.8-flash",
    currentMood: "Warm",
    bondScore: 42,
    trustScore: 55,
    energyScore: 80,
    memorySummary: "Prefers concise tech chats",
    lastMessagePreview: "Encrypted message",
    unreadCount: 0,
    pinned: true,
    avgLatencyMs: 320,
    messageCount: 2,
    createdAt: ts,
    updatedAt: ts,
  };
}

function buildValidMessage(uid, personaId) {
  const ts = new Date(Date.now() - 2000);
  return {
    userId: uid,
    personaId,
    sender: "USER",
    cipherText: "U2FsdGVkX1+encryptedCipherTextSample==",
    iv: "MTIzNDU2Nzg5MDEy",
    encryptionVersion: "AES-256-GCM-v1",
    modelUsed: "gemini-3.8-flash",
    engineUsed: "GEMINI_CLOUD",
    latencyMs: 280,
    tokensPerSec: 64.5,
    moodTag: "Warm",
    readStatus: "READ",
    createdAt: ts,
    updatedAt: ts,
  };
}

function buildValidModel(uid) {
  const ts = new Date(Date.now() - 2000);
  return {
    userId: uid,
    name: "Llama 3.2 3B Q4_K_M",
    fileName: "llama-3.2-3b-instruct-q4_k_m.gguf",
    architecture: "llama",
    quantization: "Q4_K_M",
    parameterSize: "3B",
    contextLength: 8192,
    fileSizeMb: 2048,
    endpointUrl: "http://127.0.0.1:8080/v1/chat/completions",
    accelerator: "VULKAN_GPU",
    gpuLayers: 28,
    threads: 6,
    active: true,
    createdAt: ts,
    updatedAt: ts,
  };
}

test("Unauthenticated user: denied across all collections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).set(buildValidProfile(ALICE_UID)));
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("personas").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("models").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("feedback").get());
});

test("User profile: owner create & update succeed; cross-user & ghost fields fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).set(buildValidProfile(ALICE_UID)));

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      preferredAcceleration: "NNAPI_NPU",
      onboardingCompleted: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Ghost field rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Cross-user access rejected
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).update({ displayName: "Hacked" }));
});

test("Personas & encrypted messages: Kotlin payloads & partial updates succeed; invalid bounds & future timestamps fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  const personaRef = aliceDb.collection("users").doc(ALICE_UID).collection("personas").doc("persona_maya");
  await assertSucceeds(personaRef.set(buildValidPersona(ALICE_UID)));

  // Model switch action update
  await assertSucceeds(
    personaRef.update({
      modelEngine: "LOCAL_GGUF",
      modelId: "llama-3.2-3b-instruct-q4_k_m.gguf",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Dynamic NPC adaptive mood & bond update
  await assertSucceeds(
    personaRef.update({
      currentMood: "Curious",
      bondScore: 48,
      trustScore: 60,
      energyScore: 84,
      memorySummary: "User builds Android AI apps",
      lastMessagePreview: "Encrypted message",
      unreadCount: 0,
      avgLatencyMs: 250,
      messageCount: 3,
      updatedAt: new Date(Date.now() - 400),
    })
  );

  // Reject out-of-range age (<13) or @DocumentId 'id' leakage
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("personas").doc("persona_bad").set({
      ...buildValidPersona(ALICE_UID),
      id: "persona_bad",
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("personas").doc("persona_young").set({
      ...buildValidPersona(ALICE_UID),
      age: 9,
    })
  );

  // Encrypted message create & readStatus update
  const msgRef = personaRef.collection("messages").doc("msg_001");
  await assertSucceeds(msgRef.set(buildValidMessage(ALICE_UID, "persona_maya")));
  await assertSucceeds(
    msgRef.update({
      readStatus: "READ",
      updatedAt: new Date(Date.now() - 200),
    })
  );

  // Reject future timestamp
  await assertFails(
    personaRef.collection("messages").doc("msg_future").set({
      ...buildValidMessage(ALICE_UID, "persona_maya"),
      createdAt: new Date(Date.now() + 60000),
    })
  );

  // List queries succeed for owner, fail for Bob
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("personas").get());
  await assertSucceeds(personaRef.collection("messages").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("personas").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("personas").doc("persona_maya").collection("messages").get());
});

test("Local GGUF models & feedback reports: create, update, and ownership isolation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  const modelRef = aliceDb.collection("users").doc(ALICE_UID).collection("models").doc("model_llama3");
  await assertSucceeds(modelRef.set(buildValidModel(ALICE_UID)));
  await assertSucceeds(
    modelRef.update({
      accelerator: "NNAPI_NPU",
      gpuLayers: 32,
      threads: 8,
      active: true,
      updatedAt: new Date(Date.now() - 300),
    })
  );

  const feedbackRef = aliceDb.collection("users").doc(ALICE_UID).collection("feedback").doc("fb_001");
  await assertSucceeds(
    feedbackRef.set({
      userId: ALICE_UID,
      category: "SUGGESTION",
      title: "Add Vulkan layer slider",
      description: "Would love finer GPU layer tuning for Q4_K_M models on Snapdragon.",
      appVersion: "1.0",
      deviceInfo: "Android 15",
      status: "SUBMITTED",
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Feedback is immutable after submit
  await assertFails(feedbackRef.update({ status: "RESOLVED", updatedAt: new Date(Date.now() - 200) }));

  // Bob cannot list or read Alice's models or feedback
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("models").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("feedback").get());
});
