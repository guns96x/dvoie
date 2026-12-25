// Перевірка leaveAllGroups на локальному Firestore (Emulator Suite, docs/TESTING.md):
//   FIRESTORE_EMULATOR_HOST=127.0.0.1:8080 node functions/test/groups.test.js
const assert = require("assert");
const admin = require("firebase-admin");
const { leaveAllGroups } = require("../groups");

if (!process.env.FIRESTORE_EMULATOR_HOST) { console.error("потрібен FIRESTORE_EMULATOR_HOST (лише локальний сервер!)"); process.exit(2); }
admin.initializeApp({ projectId: "dvoie-chat-1611" });
const db = admin.firestore();

(async () => {
  const run = Date.now().toString(16);
  const g = (n) => db.collection("groups").doc(`g${run}${n}`.padEnd(33, "0").slice(0, 33));
  const A = `dead${run}`;
  await g(1).set({ members: [A, "b", "c"], admins: [A, "b"], owner: A, read: { [A]: 1, b: 2 }, readAt: { [A]: 1, b: 2 }, dlv: { [A]: 1 } });
  await g(2).set({ members: ["b", A], admins: [A], owner: A });
  await g(3).set({ members: [A], admins: [A], owner: A });
  await g(4).set({ members: ["b", "c"], admins: ["b"], owner: "b" });
  await g(5).set({ members: ["b", A, "c"], admins: ["b"], owner: "b" });
  await g(1).collection("messages").doc(`x.${A}`).set({ from: "b", to: A, ct: "1" });
  await g(1).collection("messages").doc("y.c").set({ from: "b", to: "c", ct: "1" });

  const res = await leaveAllGroups(db, A);
  assert.deepStrictEqual(res, { left: 3, deleted: 1 });

  const d1 = (await g(1).get()).data();
  assert.deepStrictEqual(d1.members, ["b", "c"]);
  assert.strictEqual(d1.owner, "b", "власник — перший адмін");
  assert.deepStrictEqual(d1.admins, ["b"]);
  assert.ok(!(A in d1.read) && !(A in d1.readAt) && d1.read.b === 2 && !(A in (d1.dlv || {})), "статуси без нього");
  const d2 = (await g(2).get()).data();
  assert.strictEqual(d2.owner, "b", "без адмінів — перший учасник");
  assert.deepStrictEqual(d2.admins, ["b"]);
  assert.ok(!(await g(3).get()).exists, "порожню групу видалено");
  assert.deepStrictEqual((await g(4).get()).data().members, ["b", "c"], "чужу групу не чіпали");
  const d5 = (await g(5).get()).data();
  assert.deepStrictEqual([d5.members, d5.owner, d5.admins], [["b", "c"], "b", ["b"]], "звичайний учасник — лише зі складу");
  assert.ok(!(await g(1).collection("messages").doc(`x.${A}`).get()).exists, "його конверт прибрано");
  assert.ok((await g(1).collection("messages").doc("y.c").get()).exists, "чужий конверт лишився");
  console.log("OK leaveAllGroups:", JSON.stringify(res));
})().catch((e) => { console.error("FAIL", e); process.exit(1); });
