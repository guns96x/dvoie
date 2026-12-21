// Перевірка deleteAccount на локальному Firestore (Emulator Suite, docs/TESTING.md); вхід і сховище — підставні:
//   FIRESTORE_EMULATOR_HOST=127.0.0.1:8080 node functions/test/account.test.js
const assert = require("assert");
const admin = require("firebase-admin");
const { deleteAccount } = require("../account");

if (!process.env.FIRESTORE_EMULATOR_HOST) { console.error("потрібен FIRESTORE_EMULATOR_HOST (лише локальний сервер!)"); process.exit(2); }
admin.initializeApp({ projectId: "dvoie-chat-1611" });
const db = admin.firestore();

const run = Date.now().toString(16);
const HOUR = 3600000;
const fakeAuth = (lastSignIn, onDelete = async () => {}) => ({
  getUser: async () => ({ metadata: { lastSignInTime: new Date(lastSignIn).toUTCString() } }),
  deleteUser: onDelete,
});
const fakeBucket = (names) => ({
  names: new Set(names),
  async getFiles({ prefix }) {
    return [[...this.names].filter((n) => n.startsWith(prefix)).map((name) => ({ name, delete: async () => { this.names.delete(name); } }))];
  },
});
async function person(uid, nick) {
  await db.doc(`users/${uid}`).set({ name: "Т", usernameLower: nick });
  await db.doc(`users/${uid}/private/fcm`).set({ tokens: ["t"] });
  await db.doc(`users/${uid}/private/delete_request`).set({ deleteRequested: true, ts: 1 });
  await db.doc(`emails/h_${uid}`).set({ uid });
  await db.doc(`meshOwners/${uid}`).set({ kid: `kid_${uid}` });
  await db.doc(`meshKeys/kid_${uid}`).set({ uid, key: "k" });
  return db.doc(`users/${uid}/private/delete_request`).get();
}
const exists = async (p) => (await db.doc(p).get()).exists;

(async () => {
  // 1. Звичайне видалення: усе своє зникло, чуже лишилось
  const a = `a${run}`;
  const nick = `nick_${run}`;
  const reqA = await person(a, nick);
  await db.doc(`usernames/${nick}`).set({ uid: "other" });      // нікнейм уже зайняв хтось інший
  await db.doc(`usernames/old_${run}`).set({ uid: a });         // забутий старий нікнейм цієї ж людини
  const bucket = fakeBucket([`avatars/${a}.jpg`, `avatars/${a}_1.jpg`, `avatars/${a}X_1.jpg`, "avatars/other_1.jpg"]);
  let deleted = 0;
  assert.strictEqual(await deleteAccount({ db, auth: fakeAuth(Date.now() - HOUR, async () => { deleted++; }), bucket }, reqA), "deleted");
  assert.strictEqual(deleted, 1, "акаунт входу видалено");
  for (const p of [`users/${a}`, `users/${a}/private/fcm`, `users/${a}/private/delete_request`, `emails/h_${a}`, `meshOwners/${a}`, `meshKeys/kid_${a}`, `usernames/old_${run}`])
    assert.ok(!(await exists(p)), "лишилось " + p);
  assert.ok(await exists(`usernames/${nick}`), "чужий нікнейм не чіпаємо");
  assert.deepStrictEqual([...bucket.names].sort(), [`avatars/${a}X_1.jpg`, "avatars/other_1.jpg"].sort(), "лише свої фото профілю");

  // 2. Людина увійшла знову після запиту: акаунт живий, запит знято
  const b = `b${run}`;
  const reqB = await person(b, `b_${run}`);
  assert.strictEqual(await deleteAccount({ db, auth: fakeAuth(Date.now() + HOUR, async () => { throw new Error("не мали видаляти"); }), bucket }, reqB), "kept");
  assert.ok(await exists(`users/${b}`) && await exists(`users/${b}/private/fcm`), "профіль лишився");
  assert.ok(!(await exists(`users/${b}/private/delete_request`)), "запит знято");
  assert.strictEqual((await db.doc(`usernames/b_${run}`).get()).get("uid"), b, "нікнейм повернуто");
  const d = `d${run}`;
  const reqD = await person(d, `d_${run}`);
  await db.doc(`usernames/d_${run}`).set({ uid: "other" });
  assert.strictEqual(await deleteAccount({ db, auth: fakeAuth(Date.now() + HOUR), bucket }, reqD), "kept");
  assert.strictEqual((await db.doc(`usernames/d_${run}`).get()).get("uid"), "other", "зайнятий нікнейм не відбираємо");

  // 3. Збій входу Google: помилка назовні, запит лишається до наступної доби; потім — доробляє
  const c = `c${run}`;
  const reqC = await person(c, `c_${run}`);
  await assert.rejects(deleteAccount({ db, auth: fakeAuth(0, async () => { throw Object.assign(new Error("збій"), { code: "auth/internal-error" }); }), bucket }, reqC));
  assert.ok(await exists(`users/${c}/private/delete_request`), "запит лишився для повтору");
  const gone = Object.assign(new Error("нема"), { code: "auth/user-not-found" });
  const auth3 = { getUser: async () => { throw gone; }, deleteUser: async () => { throw gone; } };
  assert.strictEqual(await deleteAccount({ db, auth: auth3, bucket }, reqC), "deleted");
  assert.ok(!(await exists(`users/${c}`)));
  console.log("OK deleteAccount");
  process.exit(0);
})().catch((e) => { console.error(e); process.exit(1); });
