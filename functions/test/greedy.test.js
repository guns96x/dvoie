// Одна людина не вичерпає дорогих функцій (стікери, прев'ю) і не увійде з підробленим входом. Лише локальний сервер:
//   firebase emulators:exec --only auth,firestore,storage,functions "node functions/test/greedy.test.js"
const host = process.env.FIRESTORE_EMULATOR_HOST, auth = process.env.FIREBASE_AUTH_EMULATOR_HOST || "127.0.0.1:9099";
if (!host || !/^(127\.0\.0\.1|localhost):/.test(host) || !/^(127\.0\.0\.1|localhost):/.test(auth)) { console.error("потрібен FIRESTORE_EMULATOR_HOST на цьому комп'ютері"); process.exit(2); }
const P = "dvoie-chat-1611", F = `http://127.0.0.1:5001/${P}/europe-central2`;
let bad = 0; const is = (what, a, b) => { const ok = JSON.stringify(a) === JSON.stringify(b); if (!ok) bad++; console.log(ok ? "OK  " : "FAIL", what, ok ? "" : `${JSON.stringify(a)} замість ${JSON.stringify(b)}`); };
const get = async (fn, t, init = {}) => { const r = await fetch(`${F}/${fn}`, { ...init, headers: { ...(t ? { Authorization: "Bearer " + t } : {}), ...init.headers } }); return [r.status, await r.text()]; };
const b64 = (o) => Buffer.from(JSON.stringify(o)).toString("base64url");
const count = (l) => l.reduce((m, [s]) => ({ ...m, [s]: (m[s] || 0) + 1 }), {});
(async () => {
  const person = async () => (await (await fetch(`http://${auth}/identitytoolkit.googleapis.com/v1/accounts:signUp?key=x`, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ email: `g${Date.now()}${Math.random()}@x.ua`, password: "test-1234", returnSecureToken: true }) })).json()).idToken;
  const [a, b] = [await person(), await person()];
  // без входу, зі сміттям і з чужим проєктом — ніде
  const other = `${b64({ alg: "none", typ: "JWT" })}.${b64({ sub: "victim", user_id: "victim", iss: "https://securetoken.google.com/other", aud: "other", iat: 1, exp: 9999999999 })}.`;
  for (const f of ["stickerPack?name=A", "packPreview?name=A", "iceServers", "cloudTicket", "diag", "meshKey", "meshRelay"]) for (const [n, t] of [["без входу", null], ["сміття", "x.y.z"], ["чужий проєкт", other]]) is(`${f}: ${n}`, (await get(f, t))[0], 401);
  for (const n of ["../../x", "a/b", "", "x".repeat(65), "a%00b"]) is(`назва пакета «${n.slice(0, 12)}»`, (await get("stickerPack?name=" + (n.includes("%") ? n : encodeURIComponent(n)), a))[0], 400);
  // Токена бота на локальному сервері немає, тож спроба зібрати пакет — 500 «no-bot-token»; понад межу — 429 ще до роботи
  const many = await Promise.all(Array.from({ length: 30 }, (_, i) => get("stickerPack?name=Pack" + i, a)));
  if (many.some(([, x]) => x.includes("no-bot-token"))) { is("30 нових пакетів водночас: працюють лише 20", count(many), { 429: 10, 500: 20 }); is("інша людина ставить далі", (await get("stickerPack?name=Pack1", b))[0], 500); }
  else { bad++; console.log("FAIL не те середовище:", many[0]); }
  console.log(bad ? `ЖАДІБНИЙ: погано — ${bad}` : "ЖАДІБНИЙ: усе як слід"); process.exit(bad ? 1 : 0);
})().catch((e) => { console.error("FAIL", e); process.exit(1); });
