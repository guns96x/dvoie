// Мережа Dvoie (docs/MESH.md): шлюз для конвертів, що прийшли від телефона до телефона без інтернету.
// Сервер не бачить тексту — лише розгортає заголовок (чат, від кого, кому) своїм ключем відправника й кладе
// той самий шифротекст Signal у звичайний конверт chats/{chat}/messages/{id}. Далі — пуш onMessage, як завжди.
const { onRequest } = require("firebase-functions/v2/https");
const admin = require("firebase-admin");
const { FieldValue, Timestamp } = require("firebase-admin/firestore");
const crypto = require("crypto");

const db = () => admin.firestore();
const DAY = 86400000;
const MAX_PER_CALL = 50;
const RELAY_DAY = 1500;   // від одного шлюзу на добу
const KID_DAY = 1000;    // від одного відправника на добу

const b64 = (s) => Buffer.from(String(s || ""), "base64");

/** AES-256-GCM: вхід — nonce(12) ‖ шифротекст ‖ тег(16), як у Kotlin (javax.crypto «AES/GCM/NoPadding»). */
function open(key, blob, aad) {
  if (key.length !== 32 || blob.length < 12 + 16) throw new Error("short");
  const d = crypto.createDecipheriv("aes-256-gcm", key, blob.subarray(0, 12));
  d.setAAD(Buffer.from(aad, "utf8"));
  d.setAuthTag(blob.subarray(blob.length - 16));
  return Buffer.concat([d.update(blob.subarray(12, blob.length - 16)), d.final()]);
}

/** Підтвердження доставки: його можуть обчислити лише ті, хто знає CK (сервер і адресат), а носії — лише перевірити
 *  за «зобов'язанням» `a` у конверті (sha256 від токена). Так ніхто з носіїв не «погасить» чужий конверт підробленим підтвердженням. */
function ackToken(ck) {
  return crypto.createHmac("sha256", ck).update("dvoie-mesh-ack").digest().subarray(0, 16).toString("base64");
}

async function authUid(req) {
  const tok = String(req.headers.authorization || "").replace("Bearer ", "");
  return (await admin.auth().verifyIdToken(tok)).uid;
}

/** Лічильник на добу; true — ще в межах. */
async function within(id, add, limit) {
  const ref = db().collection("meshQuota").doc(id);
  return db().runTransaction(async (tx) => {
    const s = await tx.get(ref);
    const n = (s.exists ? s.get("n") : 0) + add;
    if (n > limit) return false;
    tx.set(ref, { n, exp: Timestamp.fromMillis(Date.now() + 2 * DAY) });
    return true;
  });
}

exports.within = within;   // та сама денна межа — для стікерів (index.js)

// Видати (або повернути вже виданий) ключ відправника для сервера: kid — псевдонім, а не uid.
exports.meshKey = onRequest({ region: "europe-central2", maxInstances: 3, invoker: "public", memory: "256MiB" }, async (req, res) => {
  let uid;
  try { uid = await authUid(req); } catch (e) { res.status(401).json({ error: "auth" }); return; }
  const own = db().collection("meshOwners").doc(uid);
  const out = await db().runTransaction(async (tx) => {
    const o = await tx.get(own);
    if (o.exists) {
      const k = await tx.get(db().collection("meshKeys").doc(o.get("kid")));
      if (k.exists) return { kid: o.get("kid"), key: k.get("key") };
    }
    const kid = crypto.randomBytes(12).toString("base64url");
    const key = crypto.randomBytes(32).toString("base64");
    tx.set(db().collection("meshKeys").doc(kid), { uid, key, ts: FieldValue.serverTimestamp() });
    tx.set(own, { kid });
    return { kid, key };
  });
  res.json(out);
});

/** Розгорнути й перевірити один конверт. Повертає { id, doc } або кидає з причиною. */
async function unpack(e, now, keys) {
  const id = String(e.i || "");
  if (!/^[A-Za-z0-9_-]{8,64}$/.test(id)) throw new Error("id");
  const exp = Number(e.e || 0);
  if (!(exp > now && exp < now + 8 * DAY)) throw new Error("exp");
  const kid = String(e.k || "");
  if (!/^[A-Za-z0-9_-]{8,32}$/.test(kid)) throw new Error("kid");
  let k = keys.get(kid);
  if (k === undefined) {
    const s = await db().collection("meshKeys").doc(kid).get();
    k = s.exists ? { uid: s.get("uid"), key: b64(s.get("key")) } : null;
    keys.set(kid, k);
  }
  if (!k) throw new Error("nokey");
  const ck = open(k.key, b64(e.ws), "dvoie-mesh-ws|" + id);
  const h = JSON.parse(open(ck, b64(e.c), "dvoie-mesh-c|" + id).toString("utf8"));
  if (h.from !== k.uid || typeof h.to !== "string" || h.to === h.from) throw new Error("who");
  // група: конверт на кожного учасника, id = «<повідомлення>_<отримувач>», у базі — «<повідомлення>.<отримувач>»
  const group = /^g[0-9a-f]{32}$/.test(String(h.chat));
  const pair = [h.from, h.to].sort();
  if (group ? !/^[0-9a-f]{32}$/.test(id.slice(0, 32)) || id !== id.slice(0, 32) + "_" + h.to : h.chat !== pair[0] + "_" + pair[1]) throw new Error("chat");
  if (h.v !== 2 || !Number.isInteger(h.st) || typeof h.ct !== "string" || h.ct.length > 900000) throw new Error("body");
  return { id, kid, chat: h.chat, group, msg: group ? id.slice(0, 32) + "." + h.to : id, ack: ackToken(ck), doc: { from: h.from, to: h.to, v: 2, st: h.st, ct: h.ct, mesh: true } };
}

// Телефон, що має інтернет, віддає конверти, які приніс від інших. Відповідь: ok — прийняті або вже відомі
// з токенами підтвердження [{i, a}] (носії їх прибирають і розносять підтвердження), bad — зіпсовані (просто викинути).
exports.meshRelay = onRequest({ region: "europe-central2", invoker: "public", memory: "256MiB", maxInstances: 3 }, async (req, res) => {
  let relay;
  try { relay = await authUid(req); } catch (e) { res.status(401).json({ error: "auth" }); return; }
  const list = Array.isArray(req.body && req.body.env) ? req.body.env.slice(0, MAX_PER_CALL) : [];
  if (!list.length) { res.json({ ok: [], bad: [] }); return; }
  const day = Math.floor(Date.now() / DAY);
  if (!(await within(`r_${relay}_${day}`, list.length, RELAY_DAY))) { res.status(429).json({ error: "quota" }); return; }
  const now = Date.now();
  const keys = new Map();
  const ok = [];
  const bad = [];
  for (const e of list) {
    let p;
    try { p = await unpack(e, now, keys); } catch (err) { bad.push(String(e && e.i || "")); continue; }
    try {
      // повтор (той самий конверт від іншого носія чи вдруге) — тихо «прийнято», і денна межа відправника на нього не йде
      const seen = db().collection("meshSeen").doc(p.id);
      if ((await seen.get()).exists) { ok.push({ i: p.id, a: p.ack }); continue; }
      if (!(await within(`k_${p.kid}_${day}`, 1, KID_DAY))) continue;   // ні ok, ні bad — хай спробує інший шлюз завтра
      const chat = await db().collection(p.group ? "groups" : "chats").doc(p.chat).get();
      const members = chat.exists ? chat.get("members") || [] : [];
      if (!members.includes(p.doc.from) || !members.includes(p.doc.to)) { bad.push(p.id); continue; }
      // відмітка й повідомлення — разом: підтверджувати можна лише те, що справді записано, інакше носії викинуть останні копії
      const msg = chat.ref.collection("messages").doc(p.msg);
      await db().runTransaction(async (tx) => {
        const [s, m] = await tx.getAll(seen, msg);
        if (s.exists) return;
        tx.create(seen, { exp: Timestamp.fromMillis(now + 9 * DAY) });
        // уже є — відправник сам надіслав; отримувач відсіє дубль
        if (!m.exists) tx.create(msg, { ...p.doc, ts: FieldValue.serverTimestamp() });
      });
      ok.push({ i: p.id, a: p.ack });
    } catch (err) {
      console.warn("meshRelay", err.message);
    }
  }
  res.json({ ok, bad });
});

/** Для щоденного cleanup: прострочені відмітки дублів і лічильники. */
exports.meshSweep = async () => {
  const now = Timestamp.now();
  let n = 0;
  for (const col of ["meshSeen", "meshQuota"]) {
    for (;;) {
      const q = await db().collection(col).where("exp", "<", now).limit(400).get();
      if (q.empty) break;
      const b = db().batch();
      q.docs.forEach((d) => b.delete(d.ref));
      await b.commit();
      n += q.size;
      if (q.size < 400) break;
    }
  }
  return n;
};
