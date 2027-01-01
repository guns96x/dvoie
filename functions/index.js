// Сервер нічого не знає про зміст повідомлень: тут лише шифротекст.
// Функції лише "будять" телефон отримувача через FCM.
const { onDocumentCreated, onDocumentWritten, onDocumentDeleted } = require("firebase-functions/v2/firestore");
const { onSchedule } = require("firebase-functions/v2/scheduler");
const { onRequest } = require("firebase-functions/v2/https");
const { setGlobalOptions } = require("firebase-functions/v2");
const admin = require("firebase-admin");
// Модульний імпорт: емулятор функцій підміняє admin.firestore, і admin.firestore.FieldValue там undefined (пуш падав)
const { FieldValue, Timestamp } = require("firebase-admin/firestore");
const zlib = require("zlib");
const crypto = require("crypto");
const { deleteAccount } = require("./account");
const mesh = require("./mesh");
const { seed, ticket } = require("./ticket");
const PACK_VERSION = 2; // 2 = відеостікери конвертуються в анімований WebP

admin.initializeApp();
setGlobalOptions({ region: "europe-central2", maxInstances: 3 });

const db = admin.firestore();

async function tokensOf(uid) {
  const snap = await db.doc(`users/${uid}/private/fcm`).get();
  return (snap.exists && snap.data().tokens) || [];
}

/**
 * [urgent] — розбудити телефон негайно. Лише для того, що людина побачить чи почує зараз: повідомлення, дзвінок, нове в «Спільному», нагадування.
 * Google рахує термінові пуші без сповіщення (кожна галочка в покупках) і знижує терміновість УСІМ пушам застосунку — разом із дзвінками.
 */
async function push(uid, data, ttlSeconds, urgent = true) {
  const tokens = await tokensOf(uid);
  if (!tokens.length) { console.warn("push: немає FCM-токенів", uid.slice(0, 6), data.type); return; }
  const res = await admin.messaging().sendEachForMulticast({
    tokens,
    data,
    android: { priority: urgent ? "high" : "normal", ttl: ttlSeconds * 1000 },
  });
  console.log("push", data.type, "to", uid.slice(0, 6), "tokens", tokens.length, "ok", res.successCount, "fail", res.failureCount,
    res.responses.filter((r) => r.error).map((r) => r.error.code).join(","));
  // Прибираємо мертві токени.
  const dead = [];
  res.responses.forEach((r, i) => {
    const code = r.error && r.error.code;
    if (code === "messaging/registration-token-not-registered" ||
        code === "messaging/invalid-registration-token") dead.push(tokens[i]);
  });
  if (dead.length) {
    await db.doc(`users/${uid}/private/fcm`).update({
      tokens: FieldValue.arrayRemove(...dead),
    });
  }
  // Жоден телефон не отримав через тимчасовий збій Google — помилка: функція з retry повторить
  const temp = res.responses.filter((r) => r.error && TEMPORARY.has(r.error.code)).length;
  if (!res.successCount && temp) throw new Error("push: тимчасовий збій " + data.type);
}
const TEMPORARY = new Set(["messaging/internal-error", "messaging/server-unavailable", "messaging/unknown-error",
  "messaging/message-rate-exceeded", "messaging/device-message-rate-exceeded"]);

// Пуш про повідомлення живе стільки ж, скільки конверт на сервері (28 діб — межа FCM): раніше доба, і хто вмикав телефон
// через два дні, не бачив сповіщення, доки сам не відкриє застосунок.
const MSG_TTL = 28 * 24 * 3600;
/** Пуш із повтором: збій (Firestore, FCM) — помилка, і Google запустить функцію ще раз; старшу за 15 хв подію вже не мучимо. */
async function pushRetry(event, uid, data) {
  try { await push(uid, data, MSG_TTL); } catch (e) {
    if (Date.now() - Date.parse(event.time) < 15 * 60 * 1000) throw e;
    console.error("push: не вдалося", data.type, uid.slice(0, 6), e.message);
  }
}

exports.onMessage = onDocumentCreated({ document: "chats/{chatId}/messages/{msgId}", retry: true }, async (event) => {
  const m = event.data && event.data.data();
  if (!m) return;
  await pushRetry(event, m.to, { type: "msg", chatId: event.params.chatId, msgId: event.params.msgId, sender: m.from });
});

// Групи: конверт на кожного учасника — пуш саме йому (тип gmsg, chatId = id групи).
exports.onGroupMessage = onDocumentCreated({ document: "groups/{gid}/messages/{msgId}", retry: true }, async (event) => {
  const m = event.data && event.data.data();
  if (!m || !m.to) return;
  await pushRetry(event, m.to, { type: "gmsg", chatId: event.params.gid, msgId: event.params.msgId, sender: m.from });
});

exports.onSignal = onDocumentCreated("chats/{chatId}/signals/{sigId}", async (event) => {
  const s = event.data && event.data.data();
  if (!s || !s.to) return;
  // «прийнято», «відхилено», «зайнято» теж штовхаємо — щоб дзвінок не залежав лише від живого прослуховування бази
  // (дані з'єднання ICE не штовхаємо: їх багато, застосунок сам перепитує базу, поки дзвінок з'єднується)
  if (!["offer", "hangup", "answer", "decline", "busy"].includes(s.kind)) return;
  await push(s.to, { type: s.kind === "offer" ? "call" : "hangup", chatId: event.params.chatId, sigId: event.params.sigId, sender: s.from, callId: String(s.callId || ""), video: String(!!s.video) }, 45);
});

// Встановлення пакета стікерів Telegram за посиланням t.me/addstickers/NAME.
// Сервер один раз забирає пакет через Bot API і кладе файли в наше сховище; токен бота не потрапляє в застосунок.
// Звичайні стікери — webp, анімовані (.tgs) — розпакований Lottie JSON, відео-стікери — статична мініатюра.
// Новий пакет — найдорожче, що є на сервері (пам'ять, процесор, сховище), тож на людину є денна межа. Уже зібрані віддаємо без неї.
const PACKS_DAY = 20, PREVIEWS_DAY = 200;
const quota = (kind, uid, limit) => mesh.within(`${kind}_${uid}_${Math.floor(Date.now() / 86400000)}`, 1, limit);
exports.stickerPack = onRequest({ invoker: "public", timeoutSeconds: 540, memory: "2GiB", cpu: 2 }, async (req, res) => {
  let uid;
  try {
    uid = (await admin.auth().verifyIdToken(String(req.headers.authorization || "").replace("Bearer ", ""))).uid;
  } catch (e) {
    res.status(401).json({ error: "auth" });
    return;
  }
  let name = String(req.query.name || "").trim();
  const m = name.match(/addstickers\/([A-Za-z0-9_]+)/);
  if (m) name = m[1];
  if (!/^[A-Za-z0-9_]{1,64}$/.test(name)) { res.status(400).json({ error: "name" }); return; }

  const ref = db.doc(`packs/${name}`);
  const existing = await ref.get();
  if (existing.exists && existing.data().ready && existing.data().v === PACK_VERSION) { res.json(existing.data()); return; }

  try {
    if (!(await quota("s", uid, PACKS_DAY))) { res.status(429).json({ error: "quota" }); return; }
    const doc = await buildPack(name);
    res.json(doc);
  } catch (e) {
    res.status(e.status || 500).json({ error: e.message });
  }
});

/** Файл бота Telegram. Відповідь із помилкою (429, 404) — виняток: інакше її текст ліг би в сховище як «картинка». */
async function tgFile(token, filePath) {
  const r = await fetch(`https://api.telegram.org/file/bot${token}/${filePath}`, { signal: AbortSignal.timeout(30000) });
  if (!r.ok) throw new Error("telegram file " + r.status);
  return Buffer.from(await r.arrayBuffer());
}

/** Завантажує пакет із Telegram у наше сховище й записує packs/{name}. */
async function buildPack(name) {
  const ref = db.doc(`packs/${name}`);
  const token = process.env.TELEGRAM_BOT_TOKEN;
  if (!token) throw Object.assign(new Error("no-bot-token"), { status: 500 });
  const api = (method, params) =>
    fetch(`https://api.telegram.org/bot${token}/${method}?` + new URLSearchParams(params)).then((r) => r.json());
  const set = await api("getStickerSet", { name });
  if (!set.ok) throw Object.assign(new Error("notfound"), { status: 404 });

  const bucket = admin.storage().bucket();
  const stickers = set.result.stickers.slice(0, 150);
  const out = new Array(stickers.length);
  let next = 0;
  const worker = async () => {
    while (next < stickers.length) {
      const i = next++;
      const s = stickers[i];
      try {
        const f = await api("getFile", { file_id: s.file_id });
        if (!f.ok) continue;
        const buf = await tgFile(token, f.result.file_path);
        let data = buf, ext = "webp", ct = "image/webp", kind = "image";
        if (s.is_animated && !s.is_video) { data = zlib.gunzipSync(buf, { maxOutputLength: 8 << 20 }); ext = "json"; ct = "application/json"; kind = "lottie"; }
        else if (s.is_video) {
          // Відеостікер (webm VP9 з прозорістю) → анімований WebP, який Android програє нативно.
          try { data = await webmToWebp(buf); }
          catch (e) {
            console.warn("webm convert failed", name, i, e.message);
            const th = s.thumbnail && await api("getFile", { file_id: s.thumbnail.file_id });
            if (!th || !th.ok) continue;
            data = await tgFile(token, th.result.file_path);
          }
        }
        const path = `packs/${name}/${s.file_unique_id}.${ext}`;
        // Зберігаємо старий токен поруч із новим: уже надіслані посилання не ламаються.
        let oldTok = "";
        try { const [md] = await bucket.file(path).getMetadata(); oldTok = (md.metadata && md.metadata.firebaseStorageDownloadTokens) || ""; } catch (e) {}
        const dl = crypto.randomUUID();
        await bucket.file(path).save(data, {
          contentType: ct,
          metadata: { cacheControl: "public,max-age=31536000", metadata: { firebaseStorageDownloadTokens: oldTok ? oldTok + "," + dl : dl } },
        });
        out[i] = {
          id: s.file_unique_id, kind, emoji: s.emoji || "", w: s.width || 512, h: s.height || 512,
          url: `https://firebasestorage.googleapis.com/v0/b/${bucket.name}/o/${encodeURIComponent(path)}?alt=media&token=${dl}`,
        };
      } catch (e) {
        console.warn("sticker", name, i, e.message);
      }
    }
  };
  await Promise.all(Array.from({ length: 6 }, worker));
  const got = out.filter(Boolean);
  // нічого не завантажилось — збій, а не порожній пакет назавжди (наступний запит спробує знову)
  if (!got.length) throw Object.assign(new Error("download"), { status: 502 });
  const doc = { name, title: set.result.title, stickers: got, ready: true, v: PACK_VERSION, at: Date.now() };
  await ref.set(doc);
  return doc;
}

/** webm (VP9 + альфа) → анімований WebP із прозорістю через ffmpeg. */
async function webmToWebp(buf) {
  const ffmpeg = require("ffmpeg-static");
  const { execFile } = require("child_process");
  const os = require("os");
  const fs = require("fs/promises");
  const path = require("path");
  const id = crypto.randomUUID();
  const inp = path.join(os.tmpdir(), id + ".webm");
  const out = path.join(os.tmpdir(), id + ".webp");
  await fs.writeFile(inp, buf);
  try {
    await new Promise((resolve, reject) => execFile(ffmpeg, [
      "-hide_banner", "-loglevel", "error",
      "-c:v", "libvpx-vp9", "-i", inp,         // декодер libvpx зберігає альфа-канал
      "-vf", "fps=24,scale=512:512:force_original_aspect_ratio=decrease",
      "-c:v", "libwebp_anim", "-lossless", "0", "-q:v", "60", "-compression_level", "5",
      "-loop", "0", "-an", "-vsync", "0", "-pix_fmt", "yuva420p", out,
    ], { timeout: 60000 }, (err, so, se) => (err ? reject(new Error(se || err.message)) : resolve())));
    return await fs.readFile(out);
  } finally {
    fs.unlink(inp).catch(() => {});
    fs.unlink(out).catch(() => {});
  }
}

// Прев'ю пакета для «Магазину стікерів»: назва, кількість і 5 мініатюр. Кешується назавжди.
exports.packPreview = onRequest({ invoker: "public", memory: "256MiB" }, async (req, res) => {
  let uid;
  try {
    uid = (await admin.auth().verifyIdToken(String(req.headers.authorization || "").replace("Bearer ", ""))).uid;
  } catch (e) {
    res.status(401).json({ error: "auth" });
    return;
  }
  const name = String(req.query.name || "").trim();
  if (!/^[A-Za-z0-9_]{1,64}$/.test(name)) { res.status(400).json({ error: "name" }); return; }
  const ref = db.doc(`previews/${name}`);
  const ex = await ref.get();
  if (ex.exists) { res.json(ex.data()); return; }
  if (!(await quota("p", uid, PREVIEWS_DAY))) { res.status(429).json({ error: "quota" }); return; }

  const token = process.env.TELEGRAM_BOT_TOKEN;
  const api = (method, params) =>
    fetch(`https://api.telegram.org/bot${token}/${method}?` + new URLSearchParams(params)).then((r) => r.json());
  const set = await api("getStickerSet", { name });
  if (!set.ok) { res.status(404).json({ error: "notfound" }); return; }
  const bucket = admin.storage().bucket();
  const st = set.result.stickers;
  const urls = await Promise.all(st.slice(0, 5).map(async (s, i) => {
    try {
      const th = s.thumbnail || s.thumb;
      const fid = (th && th.file_id) || (!s.is_animated && !s.is_video ? s.file_id : null);
      if (!fid) return null;
      const f = await api("getFile", { file_id: fid });
      if (!f.ok) return null;
      const buf = await tgFile(token, f.result.file_path);
      const ext = f.result.file_path.split(".").pop() || "webp";
      const path = `previews/${name}/${i}.${ext}`;
      const dl = crypto.randomUUID();
      await bucket.file(path).save(buf, {
        contentType: ext === "jpg" ? "image/jpeg" : "image/webp",
        metadata: { cacheControl: "public,max-age=31536000", metadata: { firebaseStorageDownloadTokens: dl } },
      });
      return `https://firebasestorage.googleapis.com/v0/b/${bucket.name}/o/${encodeURIComponent(path)}?alt=media&token=${dl}`;
    } catch (e) {
      return null;
    }
  }));
  const doc = {
    name, title: set.result.title, count: st.length,
    animated: !!(st[0] && st[0].is_animated), video: !!(st[0] && st[0].is_video),
    previews: urls.filter(Boolean),
  };
  // без жодної мініатюри (збій Telegram) не запам'ятовуємо: інакше пакет лишився б без прев'ю назавжди
  if (doc.previews.length) await ref.set(doc);
  res.json(doc);
});

// Діагностика тестування (docs/TESTING.md «Помилки з телефонів»): помилки, падіння, ANR і відгуки застосунку —
// анонімно в журнал функцій (Cloud Logging, ~30 днів). Без uid і вмісту повідомлень: лише коротка мітка людини
// (хеш uid — щоб групувати), версія, пристрій, місце й стек. Читати: tools/diag/report.sh (firebase functions:log --only diag).
const diagSeen = new Map(); // мітка → [час…] — не більше 60 записів за 10 хв від однієї людини
exports.diag = onRequest({ invoker: "public", memory: "256MiB", maxInstances: 3 }, async (req, res) => {
  let uid;
  try {
    uid = (await admin.auth().verifyIdToken(String(req.headers.authorization || "").replace("Bearer ", ""))).uid;
  } catch (e) {
    res.status(401).json({ error: "auth" });
    return;
  }
  const who = crypto.createHash("sha256").update("dvoie-diag|" + uid).digest("hex").slice(0, 8);
  const now = Date.now();
  const recent = (diagSeen.get(who) || []).filter((t) => now - t < 600000);
  if (recent.length >= 60) { res.status(429).end(); return; }
  recent.push(now); diagSeen.set(who, recent);
  if (diagSeen.size > 5000) for (const [k, v] of diagSeen) if (!v.length || now - v[v.length - 1] > 600000) diagSeen.delete(k);
  const b = typeof req.body === "object" && req.body ? req.body : {};
  const str = (v, n) => String(v == null ? "" : v).slice(0, n);
  // мітка — випадкова, її вигадує сам телефон (Metrics.tag): до акаунта не прив'язати навіть нам. Старі версії її не шлють — тоді відбиток uid
  const label = /^[0-9a-f]{8}$/.test(String(b.w || "")) ? String(b.w) : who;
  const entry = {
    diag: str(b.k, 12) || "err", who: label, app: str(b.app, 24), vc: Number(b.vc) || 0, device: str(b.device, 60), sdk: Number(b.sdk) || 0,
    where: str(b.where, 80), msg: str(b.msg, 400), stack: str(b.stack, 4000), text: str(b.text, 2000), t: Number(b.t) || now,
  };
  console.warn(JSON.stringify(entry));
  res.status(204).end();
});

// Не може ввійти: входу немає, тож немає й токена, а звичайний diag без нього не приймає. Без цієї адреси про людину, яка так і не ввійшла, ніхто б не дізнався.
// Приймаємо лише код невдачі, модель і версію — латиницею й коротко: ні текстів, ні міток людини. Адресу в журнал не пишемо, вона лише стримує спам у пам'яті.
const troubleSeen = new Map();
exports.signinTrouble = onRequest({ invoker: "public", memory: "256MiB", maxInstances: 2 }, (req, res) => {
  // адреса — остання в переліку: її дописує Google, а все перед нею може вигадати той, хто надсилає
  const now = Date.now(), from = String(req.headers["x-forwarded-for"] || req.ip || "?").split(",").pop().trim();
  const mine = (troubleSeen.get(from) || []).filter((t) => now - t < 600000);
  if (req.method !== "POST" || mine.length >= 10 || troubleSeen.size > 2000) {
    if (troubleSeen.size > 2000) for (const [k, v] of troubleSeen) if (now - v[v.length - 1] > 600000) troubleSeen.delete(k);
    res.status(req.method === "POST" ? 429 : 405).end(); return;
  }
  mine.push(now); troubleSeen.set(from, mine);
  const b = typeof req.body === "object" && req.body ? req.body : {};
  const word = (v, n) => String(v == null ? "" : v).replace(/[^\w .:()+,/-]/g, "").slice(0, n) || "?";   // зайві знаки прибираємо, а не весь код: з «?» причини не видно
  console.warn(JSON.stringify({ diag: "login", who: "-", app: word(b.app, 24), vc: Number(b.vc) || 0, device: word(b.device, 60), sdk: Number(b.sdk) || 0,
    why: word(b.why, 80), n: Math.min(Math.max(Number(b.n) || 1, 1), 99), t: now }));
  res.status(204).end();
});

// ICE-сервери для дзвінків: STUN Google + (якщо налаштовано) TURN Cloudflare з тимчасовими обліковими даними.
exports.iceServers = onRequest({ invoker: "public", memory: "256MiB" }, async (req, res) => {
  try {
    await admin.auth().verifyIdToken(String(req.headers.authorization || "").replace("Bearer ", ""));
  } catch (e) {
    res.status(401).json({ error: "auth" });
    return;
  }
  const servers = [{ urls: ["stun:stun.l.google.com:19302", "stun:stun1.l.google.com:19302"] }];
  const keyId = process.env.CF_TURN_KEY_ID;
  const keyToken = process.env.CF_TURN_KEY_TOKEN;
  if (keyId && keyToken) {
    try {
      const r = await fetch(`https://rtc.live.cloudflare.com/v1/turn/keys/${keyId}/credentials/generate-ice-servers`, {
        method: "POST",
        headers: { Authorization: `Bearer ${keyToken}`, "Content-Type": "application/json" },
        body: JSON.stringify({ ttl: 86400 }),
        signal: AbortSignal.timeout(5000),   // Cloudflare мовчить — дзвінок не чекає, іде далі зі STUN і запасним TURN
      });
      const j = await r.json();
      const list = Array.isArray(j.iceServers) ? j.iceServers : (j.iceServers ? [j.iceServers] : []);
      for (const s of list) servers.push({ urls: [].concat(s.urls), username: s.username, credential: s.credential });
    } catch (e) {
      console.warn("turn", e.message);
    }
  }
  // Запасний (або основний, якщо немає Cloudflare) ретранслятор зі сталими обліковими даними, напр. ExpressTURN / Metered / свій coturn:
  // TURN_URLS=turn:host:3478,turns:host:443?transport=tcp   TURN_USER=…   TURN_PASS=…
  const tUrls = (process.env.TURN_URLS || "").split(",").map((x) => x.trim()).filter(Boolean);
  if (tUrls.length && process.env.TURN_USER && process.env.TURN_PASS) {
    servers.push({ urls: tUrls, username: process.env.TURN_USER, credential: process.env.TURN_PASS });
  }
  if (!servers.some((x) => [].concat(x.urls).some((u) => String(u).startsWith("turn")))) console.warn("turn: немає жодного TURN — задайте CF_TURN_KEY_* або TURN_URLS/TURN_USER/TURN_PASS");
  res.json({ iceServers: servers, ttl: 43200 });
});

// Мережа Dvoie (docs/MESH.md): ключ відправника для шлюзу й сам шлюз.
/** Перепустка до файлів на Cloudflare — на добу. Ключа ще немає (не ввімкнено) — застосунок кладе файли у Firebase. */
exports.cloudTicket = onRequest({ invoker: "public", memory: "256MiB", maxInstances: 2, secrets: process.env.FUNCTIONS_EMULATOR === "true" ? [] : ["CLOUD_KEY"] }, async (req, res) => {
  let uid;
  try { uid = (await admin.auth().verifyIdToken(String(req.headers.authorization || "").replace("Bearer ", ""))).uid; } catch (e) { res.status(401).json({ error: "auth" }); return; }
  const s = seed();
  if (!s) { res.status(503).json({ error: "off" }); return; }
  const exp = Math.floor(Date.now() / 1000) + 86400;
  res.set("cache-control", "no-store").json({ t: ticket(s, uid, exp), exp });
});

exports.meshKey = mesh.meshKey;
exports.meshRelay = mesh.meshRelay;

// Видалення акаунтів за запитом із застосунку (вимога Google Play): users/{uid}/private/delete_request (deleteRequested=true).
// Раз на добу стираємо профіль, фото профілю, нікнейм, приватні записи (токени, журнали, статистику, пропозиції) і сам акаунт входу.
// Переписки на сервері немає (лише недоставлені шифровані конверти — їх прибирає cleanup за 30 днів). Кроки й запобіжники — account.js;
// збій — повтор наступної доби (запит лишається).
exports.cleanupDeleted = onSchedule("every day 03:30", async () => {
  const snap = await db.collectionGroup("private").where("deleteRequested", "==", true).limit(100).get();
  const deps = { db, auth: admin.auth(), bucket: admin.storage().bucket() };
  for (const req of snap.docs) {
    const uid = req.ref.parent.parent.id;
    try {
      console.log("delete account", uid.slice(0, 6), await deleteAccount(deps, req));
    } catch (e) {
      console.error("cleanupDeleted", uid.slice(0, 6), e.message);
    }
  }
});

const { noteUrgent } = require("./urgent");

// Спільне: нове, змінене чи видалене — будимо телефон партнера, щоб він оновив/скасував будильник нагадування.
// Вміст зашифрований, сервер його не бачить.
exports.onNote = onDocumentWritten("chats/{chatId}/notes/{noteId}", async (event) => {
  const before = event.data.before.exists ? event.data.before.data() : null;
  const after = event.data.after.exists ? event.data.after.data() : null;
  const members = event.params.chatId.split("_");
  const action = !before ? "create" : !after ? "delete" : "update";
  const base = { type: "note", chatId: event.params.chatId, noteId: event.params.noteId, action };
  const urgent = noteUrgent(before, after);
  if (after) {
    const peer = members.find((u) => u !== after.author);
    if (peer) await push(peer, { ...base, kind: String(after.kind || "note") }, 24 * 3600, urgent);
  } else {
    // Хто видалив — невідомо; обом (на телефоні того, хто видалив, це просто нічого не змінить).
    await Promise.all(members.map((u) => push(u, base, 24 * 3600, urgent)));
  }
});

// Спільне групи: так само будимо телефони всіх учасників, крім автора (склад — з документа групи).
exports.onGroupNote = onDocumentWritten("groups/{gid}/notes/{noteId}", async (event) => {
  const before = event.data.before.exists ? event.data.before.data() : null;
  const after = event.data.after.exists ? event.data.after.data() : null;
  const g = await db.doc(`groups/${event.params.gid}`).get();
  const members = (g.exists && g.data().members) || [];
  const action = !before ? "create" : !after ? "delete" : "update";
  const base = { type: "note", chatId: event.params.gid, noteId: event.params.noteId, action };
  const to = after ? members.filter((u) => u !== after.author) : members;
  const data = after ? { ...base, kind: String(after.kind || "note") } : base;
  await Promise.all(to.map((u) => push(u, data, 24 * 3600, noteUrgent(before, after)).catch((e) => console.warn("onGroupNote", e.message))));
});

// Групу видалено — її спільне (зашифроване) теж прибираємо: підколекції Firestore самі не зникають.
exports.onGroupDeleted = onDocumentDeleted("groups/{gid}", async (event) => {
  await db.recursiveDelete(db.collection(`groups/${event.params.gid}/notes`));
});

// Прибирання: недоставлене старше 30 днів (конверт і його файл — однаково: раніше файл зникав на 14-й день, і повідомлення
// приходило без фото), сигналінг старше доби, медіа груп старше 14 днів (docs/GROUPS.md: отримувачі їх не видаляють).
// Кроки незалежні: збій одного не зупиняє інших.
exports.cleanup = onSchedule({ schedule: "every day 04:00", timeoutSeconds: 540 }, async () => {
  const now = Date.now();
  const step = (name, fn) => fn().catch((e) => console.error("cleanup", name, e.message));
  const sweepDocs = async (group, days) => {
    const cutoff = Timestamp.fromMillis(now - days * 864e5);
    // по 500, доки не скінчиться (раніше — лише 500 за ніч: решта лежала б і накопичувалась); межа — 50 тис. за раз
    for (let i = 0; i < 100; i++) {
      const snap = await db.collectionGroup(group).where("ts", "<", cutoff).limit(500).get();
      if (snap.empty) break;
      const batch = db.batch();
      snap.docs.forEach((d) => batch.delete(d.ref));
      await batch.commit();
      if (snap.size < 500) break;
    }
  };
  const sweepFiles = async (prefix, days) => {
    const [files] = await admin.storage().bucket().getFiles({ prefix });
    const old = files.filter((f) => now - new Date(f.metadata.timeCreated).getTime() > days * 864e5);
    for (let i = 0; i < old.length; i += 50) await Promise.all(old.slice(i, i + 50).map((f) => f.delete().catch(() => {})));
  };
  await step("messages", () => sweepDocs("messages", 30));
  await step("signals", () => sweepDocs("signals", 1));
  await step("mesh", () => mesh.meshSweep());
  await step("media", () => sweepFiles("media/", 30));
  await step("gmedia", () => sweepFiles("gmedia/", 14));
});
