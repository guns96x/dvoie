// Правила Firestore для профілів, нікнеймів, пошти й конвертів. Лише локальний сервер:
//   FIRESTORE_EMULATOR_HOST=127.0.0.1:8080 node functions/test/rules.test.js
const crypto = require("crypto");
const host = process.env.FIRESTORE_EMULATOR_HOST;
if (!host) { console.error("потрібен FIRESTORE_EMULATOR_HOST (лише локальний сервер!)"); process.exit(2); }
const P = "dvoie-chat-1611";
const base = `http://${host}/v1/projects/${P}/databases/(default)/documents`;
const b64 = (o) => Buffer.from(JSON.stringify(o)).toString("base64url");
const token = (uid, email, verified = true) => `${b64({ alg: "none", typ: "JWT" })}.${b64({ sub: uid, user_id: uid, email, email_verified: verified,
  iss: `https://securetoken.google.com/${P}`, aud: P, iat: 1, exp: 9999999999, firebase: { sign_in_provider: "google.com", identities: {} } })}.`;
const val = (v) => v === null ? { nullValue: null } : Array.isArray(v) ? { arrayValue: { values: v.map(val) } } : typeof v === "number" ? { integerValue: String(v) }
  : typeof v === "boolean" ? { booleanValue: v } : typeof v === "object" ? { mapValue: fields(v) } : { stringValue: String(v) };
function fields(o) { return { fields: Object.fromEntries(Object.entries(o).map(([k, v]) => [k, val(v)])) }; }
const req = async (t, method, path, body) => (await fetch(base + path, { method, headers: { Authorization: `Bearer ${t}`, "Content-Type": "application/json" }, body: body && JSON.stringify(body) })).status;
const set = (t, path, o, mask = "") => req(t, "PATCH", path + mask, fields(o));
// запис із серверним часом у полі ts (як FieldValue.serverTimestamp у застосунку)
const mail = (t, path, o, pre = { currentDocument: { exists: false } }) => req(t, "POST", ":commit", { writes: [{ update: { name: `projects/${P}/databases/(default)/documents${path}`, ...fields(o) },
  updateTransforms: [{ fieldPath: "ts", setToServerValue: "REQUEST_TIME" }], ...pre }] });
let bad = 0;
const check = async (name, want, p) => { const s = await p; const ok = s === (want ? 200 : 403); /* відмова — саме правил, а не помилка формату */ if (!ok) bad++; console.log(ok ? "OK  " : "FAIL", name, s); };
const sha = (s) => crypto.createHash("sha256").update(s).digest("hex");

(async () => {
  const r = Date.now().toString(36), A = "ra" + r, B = "rb" + r, na = "anna_" + r, nb = "bob_" + r, ea = `a${r}@x.ua`;
  const a = token(A, ea), b = token(B, `b${r}@x.ua`);
  const prof = (n) => ({ name: "Н", username: n.toUpperCase(), usernameLower: n.toLowerCase(), online: true });
  await check("профіль без запису нікнейма — ні", false, set(a, `/users/${A}`, prof(na)));
  await check("свій нікнейм", true, set(a, `/usernames/${na}`, { uid: A }));
  await check("профіль зі своїм нікнеймом", true, set(a, `/users/${A}`, prof(na)));
  await check("«онлайн» без перевірки нікнейма", true, set(a, `/users/${A}`, { online: false }, "?updateMask.fieldPaths=online"));
  await check("Боб узяв свій", true, set(b, `/usernames/${nb}`, { uid: B }));
  await check("Боб видає себе за Анну — ні", false, set(b, `/users/${B}`, prof(na)));
  await check("Боб — напис не той, що нікнейм — ні", false, set(b, `/users/${B}`, { ...prof(nb), username: na }));
  await check("Боб зі своїм", true, set(b, `/users/${B}`, prof(nb)));
  await check("…і тепер чужий нікнейм оновленням — ні", false, set(b, `/users/${B}`, { usernameLower: na, username: na }, "?updateMask.fieldPaths=usernameLower&updateMask.fieldPaths=username"));
  await check("чужий профіль читати", true, req(b, "GET", `/users/${A}`));
  const q = (limit) => ({ structuredQuery: { from: [{ collectionId: "users" }], ...(limit ? { limit } : {}) } });
  await check("пошук до 10", true, req(b, "POST", ":runQuery", q(10)));
  await check("усі профілі одним запитом — ні", false, req(b, "POST", ":runQuery", q(0)));
  await check("своя пошта відбитком", true, set(a, `/emails/${sha(ea)}`, { uid: A }));
  await check("чужа пошта — ні", false, set(b, `/emails/${sha(ea)}`, { uid: B }));
  await check("непідтверджена пошта — ні", false, set(token(B, `c${r}@x.ua`, false), `/emails/${sha(`c${r}@x.ua`)}`, { uid: B }));
  await check("знайти за відбитком", true, req(b, "GET", `/emails/${sha(ea)}`));
  await check("перелічити пошти — ні", false, req(b, "GET", "/emails"));
  const id = [A, B].sort().join("_"), env = { from: A, to: B, v: 2, st: 2, ct: "x" };
  await check("чат", true, set(a, `/chats/${id}`, { members: [A, B].sort() }));
  // Службові поля чату: як пише застосунок (update з крапкою) — і чого не можна
  const up = (t, field, uid, v) => req(t, "PATCH", `/chats/${id}?updateMask.fieldPaths=${field}${uid ? "." + uid : ""}`, fields(v === undefined ? {} : { [field]: uid ? { [uid]: v } : v }));
  const box = (n) => ({ eph: "e", iv: "i", ct: "x".repeat(n) });
  await check("чат удруге, той самий склад", true, set(a, `/chats/${id}`, { members: [A, B].sort() }, "?updateMask.fieldPaths=members"));
  for (const f of ["read", "readAt", "dlv", "typing"]) await check(`своє «${f}»`, true, up(a, f, A, 5));
  await check("«прочитано» за іншого — ні", false, up(a, "read", B, 5));
  await check("«прочитано» текстом — ні", false, up(a, "read", A, "x".repeat(1000)));
  await check("своя дія", true, up(a, "act", A, { k: "voice", t: 5 }));
  await check("дія-роман — ні", false, up(a, "act", A, { k: "x".repeat(5000), t: 5 }));
  await check("ділюся музикою", true, up(a, "npOn", A, true));
  await check("моя пісня з обкладинкою", true, up(a, "np", A, box(90000)));
  await check("пісня поруч із піснею співрозмовника", true, up(b, "np", B, box(90000)));
  await check("пісня на 200 КБ — ні", false, up(a, "np", A, box(200000)));
  await check("пісню прибрано", true, up(a, "np", A));
  await check("чужу пісню прибрати — ні", false, up(a, "np", B));
  await check("жива геопозиція", true, up(a, "live", A, box(300)));
  await check("невідоме поле — ні", false, up(a, "junk", "", "x"));
  await check("склад особистого чату змінити — ні", false, up(a, "members", "", [A, "zzz"]));
  await check("сторонній — ні", false, up(token("rz" + r, `z${r}@x.ua`), "read", "rz" + r, 5));
  await check("конверт", true, mail(a, `/chats/${id}/messages/m1`, env));
  await check("конверт без серверного часу — ні", false, set(a, `/chats/${id}/messages/m3`, env));
  await check("конверт із вигаданим часом — ні", false, set(a, `/chats/${id}/messages/m3`, { ...env, ts: 4102444800 }));
  await check("старий формат без Signal — ні", false, mail(a, `/chats/${id}/messages/m3`, { from: A, to: B, eph: "e", iv: "i", ct: "x" }));
  await check("конверт із зайвим полем — ні", false, mail(a, `/chats/${id}/messages/m3`, { ...env, mesh: true }));
  await check("повтор того самого конверта — відмова (застосунок має впізнати свій)", false, mail(a, `/chats/${id}/messages/m1`, env, {}));
  await check("відправник бачить, що конверт уже там", true, req(a, "GET", `/chats/${id}/messages/m1`));
  await check("конверт від чужого імені — ні", false, mail(b, `/chats/${id}/messages/m2`, env));
  // читання й видалення — без перевірки складу чату, лише за «кому»/«від кого»; скринька — один запит на всі чати
  const C = "rc" + r, c = token(C, `c${r}@x.ua`);
  const inbox = (to, group = true) => ({ structuredQuery: { from: [{ collectionId: "messages", allDescendants: group }],
    ...(to ? { where: { fieldFilter: { field: { fieldPath: "to" }, op: "EQUAL", value: { stringValue: to } } } } : {}) } });
  const count = async (t, q, path = "") => { const x = await fetch(`${base}${path}:runQuery`, { method: "POST", headers: { Authorization: `Bearer ${t}`, "Content-Type": "application/json" }, body: JSON.stringify(q) });
    return x.status === 200 ? (await x.json()).filter((d) => d.document).length : -x.status; };
  const eq = async (name, want, p) => { const s = await p; if (s !== want) bad++; console.log(s === want ? "OK  " : "FAIL", name, s); };
  const gid = "g" + crypto.randomBytes(16).toString("hex"), mid = crypto.randomBytes(16).toString("hex");
  await check("група", true, set(a, `/groups/${gid}`, { members: [A, B], admins: [A], owner: A }));
  const gup = (t, field, uid, v) => req(t, "PATCH", `/groups/${gid}?updateMask.fieldPaths=${field}.${uid}`, fields(v === undefined ? {} : { [field]: { [uid]: v } }));
  for (const f of ["read", "readAt", "dlv", "typing"]) await check(`група: своє «${f}»`, true, gup(b, f, B, 5));
  await check("група: своя дія", true, gup(b, "act", B, { k: "voice", t: 5 }));
  await check("група: «прочитано» за іншого — ні", false, gup(b, "read", A, 5));
  await check("група: позначка-роман — ні", false, gup(b, "read", B, "x".repeat(100000)));
  await check("група: дія-роман — ні", false, gup(b, "act", B, { k: "x".repeat(100000), t: 5 }));
  await check("група: зайве поле в дії — ні", false, gup(b, "act", B, { k: "voice", t: 5, x: "y" }));
  await check("група: позначка адміна", true, gup(a, "read", A, 7));
  await check("група: чужу позначку прибирає не адмін — ні", false, gup(b, "read", A));
  await check("група: адмін прибирає чужу позначку", true, gup(a, "act", B));
  await check("група: свою прибрати можна", true, gup(b, "read", B));
  await check("група із зайвим полем — ні", false, set(a, `/groups/g${crypto.randomBytes(16).toString("hex")}`, { members: [A, B], admins: [A], owner: A, junk: "x" }));
  await check("чат із зайвим полем — ні", false, set(a, `/chats/${[A, "zz" + r].sort().join("_")}`, { members: [A, "zz" + r].sort(), junk: "x" }));
  const nt = (o = {}) => ({ p: { eph: "e", iv: "i", ct: "x" }, m: { eph: "e", iv: "i", ct: "x" }, author: A, kind: "list", ts: 1, upd: 1, ...o });
  await check("список без позначки часу (стара версія)", true, set(a, `/chats/${id}/notes/n1`, nt()));
  await check("список із позначкою часу", true, set(a, `/chats/${id}/notes/n2`, nt({ al: true })));
  await check("позначка часу текстом — ні", false, set(a, `/chats/${id}/notes/n3`, nt({ al: "x".repeat(100) })));
  await check("конверт у групі", true, mail(a, `/groups/${gid}/messages/${mid}.${B}`, env));
  await eq("скринька Боба: особистий чат і група разом", 2, count(b, inbox(B)));
  await check("скринька Боба чужими руками — ні", false, req(c, "POST", ":runQuery", inbox(B)));
  await check("усі конверти без «кому» — ні", false, req(b, "POST", ":runQuery", inbox(null)));
  await eq("старий спосіб: конверти одного чату", 1, count(b, inbox(B, false), `/chats/${id}`));
  await check("чужий конверт читати — ні", false, req(c, "GET", `/chats/${id}/messages/m1`));
  await check("чужий конверт видалити — ні", false, req(c, "DELETE", `/chats/${id}/messages/m1`));
  await check("отримувач видаляє", true, req(b, "DELETE", `/chats/${id}/messages/m1`));
  await check("…і вдруге — не помилка", true, req(b, "DELETE", `/chats/${id}/messages/m1`));
  const sig = { from: A, to: B, kind: "offer", callId: "1", ct: "x", eph: "e", iv: "i" };
  await check("сигнал із вигаданим часом — ні", false, set(a, `/chats/${id}/signals/s0`, { ...sig, ts: 1 }));
  await check("сигнал дзвінка", true, mail(a, `/chats/${id}/signals/s1`, sig));
  await check("сигнал не учаснику чату — ні", false, mail(a, `/chats/${id}/signals/s2`, { ...sig, to: C }));
  await check("чужий сигнал читати — ні", false, req(c, "GET", `/chats/${id}/signals/s1`));
  await check("чужий сигнал видалити — ні", false, req(c, "DELETE", `/chats/${id}/signals/s1`));
  await check("сигнал читає отримувач", true, req(b, "GET", `/chats/${id}/signals/s1`));
  await check("…і видаляє", true, req(b, "DELETE", `/chats/${id}/signals/s1`));
  console.log(bad ? `ПРОВАЛІВ: ${bad}` : "усі правила — як треба");
  process.exit(bad ? 1 : 0);
})();
