// Напад на сервер (docs/CHECK.md): чужа людина (C), незареєстрований (N) і зловмисний співрозмовник (B) пробують УСЕ, що є в базі й сховищі.
// Перелік дій — повний добуток «хто × документ × дія», а не вибрані приклади: нове місце в базі — рядок у DOCS.
//   FIRESTORE_EMULATOR_HOST=127.0.0.1:8080 STORAGE_HOST=127.0.0.1:9199 node functions/test/attack.test.js     (лише локальний сервер!)
const crypto = require("crypto"), fs = require("fs"), path = require("path");
const host = process.env.FIRESTORE_EMULATOR_HOST, sto = process.env.STORAGE_HOST;
if (!host || !/^(127\.0\.0\.1|localhost):/.test(host)) { console.error("потрібен FIRESTORE_EMULATOR_HOST на цьому комп'ютері"); process.exit(2); }
const P = "dvoie-chat-1611", base = `http://${host}/v1/projects/${P}/databases/(default)/documents`, name = (p) => `projects/${P}/databases/(default)/documents${p}`;
const b64 = (o) => Buffer.from(JSON.stringify(o)).toString("base64url");
const token = (uid) => `${b64({ alg: "none", typ: "JWT" })}.${b64({ sub: uid, user_id: uid, email: uid + "@x.ua", email_verified: true, iss: `https://securetoken.google.com/${P}`, aud: P, iat: 1, exp: 9999999999, firebase: { sign_in_provider: "google.com", identities: {} } })}.`;
const val = (v) => v === null ? { nullValue: null } : Array.isArray(v) ? { arrayValue: { values: v.map(val) } } : typeof v === "number" ? { integerValue: String(v) } : typeof v === "boolean" ? { booleanValue: v }
  : typeof v === "object" ? { mapValue: fields(v) } : { stringValue: String(v) };
const fields = (o) => ({ fields: Object.fromEntries(Object.entries(o).map(([k, v]) => [k, val(v)])) });
const req = async (t, method, url, body) => (await fetch(url, { method, headers: { ...(t ? { Authorization: `Bearer ${t}` } : {}), "Content-Type": "application/json" }, body: body && JSON.stringify(body) })).status;
const at = (p) => base + p;
const put = (t, p, o, mask) => req(t, "PATCH", at(p) + (mask ? "?" + mask.map((m) => `updateMask.fieldPaths=${encodeURIComponent(m)}`).join("&") : ""), fields(o));
const mail = (t, p, o) => req(t, "POST", at(":commit"), { writes: [{ update: { name: name(p), ...fields(o) }, updateTransforms: [{ fieldPath: "ts", setToServerValue: "REQUEST_TIME" }], currentDocument: { exists: false } }] });
let bad = 0, n = 0; const known = [];
const no = async (what, p) => { const s = await p; n++; if (s !== 403 && s !== 401) { bad++; console.log("ДІРА", what, s); } };
const yes = async (what, p) => { const s = await p; n++; if (s !== 200) { bad++; console.log("ЗЛАМАНО", what, s); } };
/** Слабке місце, про яке знаємо (docs/KNOWN.md): не падаємо, але й не мовчимо; закрили — тест скаже прибрати рядок. */
const weak = async (what, p) => { const s = await p; n++; if (s === 200) known.push(what); else { bad++; console.log("ВЖЕ ЗАКРИТО — перенести в no():", what, s); } };

(async () => {
  const r = Date.now().toString(36), [A, B, C] = ["a", "b", "c"].map((x) => `z${x}${r}`), [a, b, c] = [A, B, C].map(token), chat = `${A}_${B}`, env = { eph: "e", iv: "i", ct: "x" };
  const gid = "g" + crypto.randomBytes(16).toString("hex"), mid = crypto.randomBytes(16).toString("hex"), G = `/groups/${gid}`, K = `/chats/${chat}`;
  const prof = (u) => ({ name: "Н", username: u, usernameLower: u.toLowerCase(), online: true });
  for (const [t, u] of [[a, A], [b, B], [c, C]]) { await yes("нікнейм", put(t, `/usernames/${u}`, { uid: u })); await yes("профіль", put(t, `/users/${u}`, prof(u))); await yes("токени", put(t, `/users/${u}/private/fcm`, { tokens: ["t"] })); }
  await yes("чат", put(a, K, { members: [A, B] })); await yes("група", put(a, G, { members: [A, B], admins: [A], owner: A, addAll: false }));
  const env2 = { from: A, to: B, v: 2, st: 2, ct: "x" };
  const note = (by) => ({ p: env, m: env, author: by, kind: "note", ts: 1, upd: 1 }), wish = (by) => ({ p: env, m: env, owner: by, ts: 1 }), gnote = (by) => ({ k: { [A]: env, [B]: env }, author: by, kind: "note", ts: 1, upd: 1 });
  await yes("конверт", mail(a, `${K}/messages/m1`, env2)); await yes("конверт групи", mail(a, `${G}/messages/${mid}.${B}`, env2));
  await yes("нотатка", put(a, `${K}/notes/n1`, note(A))); await yes("бажання", put(a, `${K}/wishes/w1`, wish(A))); await yes("нотатка групи", put(a, `${G}/notes/n1`, gnote(A)));
  await yes("сигнал", mail(a, `${K}/signals/s1`, { from: A, to: B, kind: "offer", callId: "c", video: false, ct: "x" }));

  // 1. Чужий і незареєстрований: кожен документ × кожна дія
  const DOCS = { [`/users/${A}/private/fcm`]: { tokens: ["x"] }, [K]: { members: [A, B] }, [`${K}/messages/m1`]: env2, [`${K}/notes/n1`]: note(A), [`${K}/wishes/w1`]: wish(A), [`${K}/signals/s1`]: { from: A, to: B, ct: "x" },
    [G]: { members: [A, B, C], admins: [A, C], owner: C }, [`${G}/messages/${mid}.${B}`]: env2, [`${G}/notes/n1`]: gnote(A), "/mesh/x": { a: 1 }, "/reports/x": { a: 1 }, "/config/x": { a: 1 }, "/admin/x": { a: 1 } };
  for (const [who, t] of [["чужий", c], ["без входу", null]]) for (const [d, body] of Object.entries(DOCS)) {
    await no(`${who} читає ${d}`, req(t, "GET", at(d))); await no(`${who} пише ${d}`, put(t, d, body)); await no(`${who} видаляє ${d}`, req(t, "DELETE", at(d)));
    if (d.split("/").length % 2 === 1) await no(`${who} перелічує теку ${d}`, req(t, "GET", at(d.replace(/\/[^/]+$/, ""))));
  }
  for (const d of [`/users/${A}`, `/usernames/${A}`, "/emails/x", "/packs/x"]) { await no(`без входу читає ${d}`, req(null, "GET", at(d))); await no(`чужий видаляє ${d}`, req(c, "DELETE", at(d))); await no(`чужий пише ${d}`, put(c, d, { uid: C, ...prof(A) })); }
  // чужа тека «навздогад»: створити чат, конверт чи групу від чужого імені
  await no("чат за двох без себе", put(c, `/chats/${A}_${B}x`, { members: [A, B + "x"] })); await no("чат на трьох", put(c, `/chats/${A}_${C}`, { members: [A, B, C] }));
  await no("конверт у чужий чат", mail(c, `${K}/messages/m9`, { ...env2, from: C })); await no("конверт у чужу групу", mail(c, `${G}/messages/${mid}.${A}`, { ...env2, from: C, to: A }));
  await no("група, де я не власник", put(c, `/groups/g${"0".repeat(32)}`, { members: [A, C], admins: [A], owner: A })); await no("група на 51", put(c, `/groups/g${"1".repeat(32)}`, { members: [C, ...Array(50).fill(0).map((_, i) => "u" + i)], admins: [C], owner: C }));
  // запити крізь усю базу
  const q = (id, f) => ({ structuredQuery: { from: [{ collectionId: id, allDescendants: true }], ...(f ? { where: { fieldFilter: { field: { fieldPath: f[0] }, op: "EQUAL", value: { stringValue: f[1] } } } } : {}) } });
  for (const id of ["messages", "notes", "wishes", "signals", "private", "chats", "groups"]) for (const [who, t] of [["чужий", c], ["без входу", null]]) { await no(`${who}: усі ${id}`, req(t, "POST", at(":runQuery"), q(id))); await no(`${who}: ${id} від A`, req(t, "POST", at(":runQuery"), q(id, ["from", A]))); await no(`${who}: ${id} для B`, req(t, "POST", at(":runQuery"), q(id, ["to", B]))); }

  // 2. Зловмисний співрозмовник: учасник, але лізе не в своє
  await no("B змінює склад чату", put(b, K, { members: [B, C] }, ["members"])); await no("B видаляє чат", req(b, "DELETE", at(K)));
  await no("B підписує нотатку іменем A", put(b, `${K}/notes/n2`, note(A))); await no("B править чуже бажання", put(b, `${K}/wishes/w1`, { ...wish(A), p: { ...env, ct: "підміна" } })); await no("B стає власником бажання", put(b, `${K}/wishes/w1`, wish(B)));
  await no("B видаляє чуже бажання", req(b, "DELETE", at(`${K}/wishes/w1`))); await yes("B бронює", put(b, `${K}/wishes/w1`, { rsv: env }, ["rsv"])); await no("B роздуває бронь", put(b, `${K}/wishes/w1`, { rsv: { ...env, ct: "x".repeat(2000) } }, ["rsv"]));
  await no("B роздуває нотатку", put(b, `${K}/notes/n3`, { ...note(B), p: { ...env, ct: "x".repeat(250000) } })); await no("B пише від імені A", mail(b, `${K}/messages/m8`, env2)); await no("B сам собі", mail(b, `${K}/messages/m8`, { ...env2, from: B, to: B }));
  await no("B стає адміном групи", put(b, G, { admins: [A, B] }, ["admins"])); await no("B стає власником групи", put(b, G, { owner: B }, ["owner"])); await no("B додає C без дозволу", put(b, G, { members: [A, B, C] }, ["members"]));
  await no("B вилучає A", put(b, G, { members: [B] }, ["members"])); await no("B вмикає «додають усі»", put(b, G, { addAll: true }, ["addAll"])); await no("B видаляє групу", req(b, "DELETE", at(G)));
  await no("B пише конверт групи від A", mail(b, `${G}/messages/${mid}.${A}`, { ...env2, from: A, to: A })); await no("B кладе конверт під чужий номер", mail(b, `${G}/messages/${mid}.${C}`, { ...env2, from: B, to: A }));
  await no("B підписує нотатку групи іменем A", put(b, `${G}/notes/n2`, gnote(A)));
  await no("A виганяє власника — себе — і лишає групу нічиєю", put(a, G, { members: [B], admins: [B] }, ["members", "admins"]));
  await no("учасник групи пише «прочитано» за іншого", put(b, G, { read: { [A]: 99 } }, [`read.${A}`])); await no("співрозмовник пише «прочитано» за мене", put(b, K, { read: { [A]: 99 } }, [`read.${A}`]));
  await no("співрозмовник кладе в документ чату будь-які поля", put(b, K, { junk: "x".repeat(1000) }, ["junk"]));

  // 3. Сховище файлів
  if (sto) {
    const bucket = `${P}.firebasestorage.app`, u = (p, q = "") => `http://${sto}/v0/b/${bucket}/o/${encodeURIComponent(p)}${q}`;
    const file = async (t, m, p, size = 10, type = "application/octet-stream") => { const up = m === "POST"; const x = await fetch(up ? `http://${sto}/v0/b/${bucket}/o?name=${encodeURIComponent(p)}` : u(p, m === "GET" ? "?alt=media" : ""), { method: m, headers: { ...(t ? { Authorization: `Bearer ${t}` } : {}), "Content-Type": type }, body: up ? Buffer.alloc(size) : undefined }); await x.arrayBuffer(); return x.status === 204 ? 200 : x.status; };
    await yes("файл чату", file(a, "POST", `media/${chat}/f1`)); await yes("файл групи", file(a, "POST", `gmedia/${gid}/f1`)); await yes("аватарка", file(a, "POST", `avatars/${A}.jpg`, 10, "image/jpeg")); await yes("B читає", file(b, "GET", `media/${chat}/f1`));
    for (const [who, t] of [["чужий", c], ["без входу", null]]) for (const p of [`media/${chat}/f1`, `gmedia/${gid}/f1`, "backup/x", "x"]) { await no(`${who} читає ${p}`, file(t, "GET", p)); await no(`${who} пише ${p}2`, file(t, "POST", p + "2")); await no(`${who} видаляє ${p}`, file(t, "DELETE", p)); }
    await no("чужа аватарка", file(c, "POST", `avatars/${A}.jpg`, 10, "image/jpeg")); await no("аватарка — не картинка", file(a, "POST", `avatars/${A}_1.jpg`, 10, "text/html")); await no("аватарка 3 МБ", file(a, "POST", `avatars/${A}_2.jpg`, 3 << 20, "image/jpeg"));
    await no("B переписує файл групи", file(b, "POST", `gmedia/${gid}/f1`)); await no("B видаляє файл групи", file(b, "DELETE", `gmedia/${gid}/f1`)); await no("без входу аватарка", file(null, "GET", `avatars/${A}.jpg`));
    await no("схожий чат (підрядок імені)", file(c, "GET", `media/${chat}x_${A}/f1`));
  } else console.log("ПРОПУЩЕНО: сховище (немає STORAGE_HOST)");

  // 4. Нова тека в правилах без нападу на неї — це дірка в самій перевірці
  const rules = fs.readFileSync(path.join(__dirname, "../../firestore.rules"), "utf8"), tops = [...rules.matchAll(/match \/(\w+)\/\{/g)].map((m) => m[1]).filter((x) => x !== "databases");
  const seen = new Set(["users", "private", "usernames", "emails", "packs", "groups", "messages", "notes", "chats", "wishes", "signals"]);
  for (const x of new Set(tops)) if (!seen.has(x)) { bad++; console.log("НЕ ПЕРЕВІРЯЄТЬСЯ нова тека:", x); }

  if (known.length) console.log("Відомі слабкі місця (docs/KNOWN.md):\n  " + known.join("\n  "));
  console.log(bad ? `НАПАД: ${bad} із ${n} — погано` : `НАПАД: ${n} спроб, усе як слід`); process.exit(bad ? 1 : 0);
})().catch((e) => { console.error("FAIL", e); process.exit(1); });
