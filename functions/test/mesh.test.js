// Шлюз мережі Dvoie (functions/mesh.js) на локальному Firestore (Emulator Suite, docs/TESTING.md):
//   FIRESTORE_EMULATOR_HOST=127.0.0.1:8080 node functions/test/mesh.test.js
const assert = require("assert");
const crypto = require("crypto");
const admin = require("firebase-admin");

if (!process.env.FIRESTORE_EMULATOR_HOST) { console.error("потрібен FIRESTORE_EMULATOR_HOST (лише локальний сервер!)"); process.exit(2); }
admin.initializeApp({ projectId: "dvoie-chat-1611" });
admin.auth().verifyIdToken = async (t) => ({ uid: t });   // токен у тесті = uid
const mesh = require("../mesh");
const db = admin.firestore();

// як у Kotlin MeshCrypto: nonce(12) ‖ шифротекст ‖ тег(16)
function seal(key, plain, aad) {
  const n = crypto.randomBytes(12);
  const c = crypto.createCipheriv("aes-256-gcm", key, n);
  c.setAAD(Buffer.from(aad, "utf8"));
  const out = Buffer.concat([c.update(plain), c.final()]);
  return Buffer.concat([n, out, c.getAuthTag()]).toString("base64");
}
function env(id, kidKey, h, exp = Date.now() + 86400000) {
  const ck = crypto.randomBytes(32);
  const tok = crypto.createHmac("sha256", ck).update("dvoie-mesh-ack").digest().subarray(0, 16);
  return {
    a: crypto.createHash("sha256").update(tok).digest().subarray(0, 16).toString("base64"),
    i: id, e: exp, h: 0, k: kidKey.kid,
    ws: seal(Buffer.from(kidKey.key, "base64"), ck, "dvoie-mesh-ws|" + id),
    c: seal(ck, Buffer.from(JSON.stringify(h)), "dvoie-mesh-c|" + id),
  };
}
function call(fn, uid, body) {
  return new Promise((resolve) => {
    const res = { code: 200, status(c) { this.code = c; return this; }, json(j) { resolve({ code: this.code, j }); } };
    fn({ method: "POST", headers: { authorization: "Bearer " + uid }, body }, res);
  });
}

(async () => {
  const run = Date.now().toString(16);
  const A = `a${run}`, B = `b${run}`, C = `c${run}`;
  const chat = [A, B].sort().join("_");
  await db.doc(`chats/${chat}`).set({ members: [A, B].sort() });

  const kA = (await call(mesh.meshKey, A, {})).j;
  const kA2 = (await call(mesh.meshKey, A, {})).j;
  assert.deepStrictEqual(kA, kA2, "ключ видається один раз");
  const kC = (await call(mesh.meshKey, C, {})).j;
  assert.notStrictEqual(kA.kid, kC.kid);

  const h = { chat, from: A, to: B, v: 2, st: 1, ct: "Y2lwaGVy" };
  const good = env(`m${run}1`, kA, h);
  let r = await call(mesh.meshRelay, C, { env: [good] });
  assert.deepStrictEqual(r.j.bad, []);
  assert.strictEqual(r.j.ok[0].i, good.i);
  // токен підтвердження збігається із «зобов'язанням» у конверті
  assert.strictEqual(crypto.createHash("sha256").update(Buffer.from(r.j.ok[0].a, "base64")).digest().subarray(0, 16).toString("base64"), good.a);
  const doc = (await db.doc(`chats/${chat}/messages/${good.i}`).get()).data();
  assert.strictEqual(doc.from, A); assert.strictEqual(doc.to, B); assert.strictEqual(doc.ct, h.ct); assert.strictEqual(doc.mesh, true);

  // повтор від іншого носія: «прийнято», але отримувач уже забрав — нового конверта не з'являється
  await db.doc(`chats/${chat}/messages/${good.i}`).delete();
  r = await call(mesh.meshRelay, B, { env: [good] });
  assert.deepStrictEqual(r.j.ok.map((x) => x.i), [good.i]);
  assert.ok(!(await db.doc(`chats/${chat}/messages/${good.i}`).get()).exists, "повтор не відтворює конверт");

  // підроблене: C видає себе за A (свій kid, але from = A) — відхилено
  const forged = env(`m${run}2`, kC, h);
  // зіпсоване: змінений шифротекст заголовка
  const broken = env(`m${run}3`, kA, h); broken.c = broken.c.slice(0, -6) + "AAAAAA";
  // чужий чат: A пише в чат, де його немає
  const other = env(`m${run}4`, kA, { ...h, to: C, chat: [A, C].sort().join("_") });
  // прострочене
  const old = env(`m${run}5`, kA, h, Date.now() - 1000);
  r = await call(mesh.meshRelay, C, { env: [forged, broken, other, old] });
  assert.deepStrictEqual(r.j.ok, []);
  assert.deepStrictEqual(r.j.bad.sort(), [forged.i, broken.i, other.i, old.i].sort());
  for (const e of [forged, other]) assert.ok(!(await db.doc(`chats/${chat}/messages/${e.i}`).get()).exists);

  // повтори не з'їдають денної межі відправника (200): 1 справжній + 2 нові, а повторів — скільки завгодно
  const quota = async () => (await db.doc(`meshQuota/k_${kA.kid}_${Math.floor(Date.now() / 86400000)}`).get()).get("n");
  const q0 = await quota();
  for (let i = 0; i < 5; i++) await call(mesh.meshRelay, `z${run}${i}`, { env: [good] });
  assert.strictEqual(await quota(), q0, "повтор не рахується");

  // запис не вдався — не підтверджуємо, і наступна спроба доставляє
  const later = env(`m${run}6`, kA, h);
  const real = db.runTransaction;
  let n = 0;
  db.runTransaction = function (f) { return ++n === 3 ? Promise.reject(new Error("unavailable")) : real.call(db, f); };   // 1-2 — лічильники, 3 — запис
  r = await call(mesh.meshRelay, C, { env: [later] });
  db.runTransaction = real;
  assert.deepStrictEqual([r.j.ok, r.j.bad], [[], []], "без запису немає підтвердження");
  r = await call(mesh.meshRelay, C, { env: [later] });
  assert.deepStrictEqual(r.j.ok.map((x) => x.i), [later.i]);
  assert.ok((await db.doc(`chats/${chat}/messages/${later.i}`).get()).exists, "друга спроба доставила");

  // група: кожному учасникові свій конверт; чужий, не учасник, не та назва й не та група — відхилено
  const gid = "g" + crypto.randomBytes(16).toString("hex"), msg = crypto.randomBytes(16).toString("hex");
  await db.doc(`groups/${gid}`).set({ members: [A, B] });
  const g = { chat: gid, from: A, to: B, v: 2, st: 1, ct: "Z3JvdXA=" };
  const gGood = env(`${msg}_${B}`, kA, g);
  const gBad = [env(`${msg}_${C}`, kA, { ...g, to: C }), env(`${msg}_${B}`, kC, { ...g, from: C }), env(`${msg}_${A}`, kA, g), env(`${msg}`, kA, g), env(`${msg}_${B}`, kA, { ...g, chat: "g" + "0".repeat(32) }), env(`${msg}_${B}`, kA, { ...g, chat: gid + "/x" })];
  for (const e of gBad) { r = await call(mesh.meshRelay, C, { env: [e] }); assert.deepStrictEqual([r.j.ok, r.j.bad], [[], [e.i]]); }
  r = await call(mesh.meshRelay, C, { env: [gGood] });
  assert.deepStrictEqual(r.j.ok.map((x) => x.i), [gGood.i]);
  const gd = (await db.doc(`groups/${gid}/messages/${msg}.${B}`).get()).data();
  assert.deepStrictEqual([gd.from, gd.to, gd.ct, gd.mesh], [A, B, g.ct, true]);

  console.log("mesh: OK");
  process.exit(0);
})().catch((e) => { console.error(e); process.exit(1); });
