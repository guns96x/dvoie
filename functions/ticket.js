// Перепустка до файлів і живого зв'язку на Cloudflare (docs/CLOUD.md): «<мітка людини>.<до якої секунди>.<підпис Ed25519>».
// Вхід Google туди не потрапляє ніколи: з ним можна діяти в базі від імені людини, а з перепусткою — лише класти й брати зашифровані файли.
// На Cloudflare лежить тільки відкритий ключ, тож видати перепустку сам собі він не може.
const crypto = require("crypto");

/** Таємний ключ — 32 байти, base64url, CLOUD_KEY. На локальному сервері — перевірний; CLOUD_PROBE — проба справжнього Cloudflare (tools/e2e/real.mjs). */
const seed = (env = process.env) =>
  env.FUNCTIONS_EMULATOR === "true" ? (env.CLOUD_PROBE ? Buffer.from(env.CLOUD_PROBE, "base64url") : crypto.createHash("sha256").update("dvoie-dev").digest()) :
  env.CLOUD_KEY ? Buffer.from(env.CLOUD_KEY, "base64url") : null;
const key = (s) => crypto.createPrivateKey({ key: Buffer.concat([Buffer.from("302e020100300506032b657004220420", "hex"), s]), format: "der", type: "pkcs8" });

/** Відкритий ключ — у cloud/wrangler.jsonc, KEY. */
const pub = (s) => crypto.createPublicKey(key(s)).export({ format: "jwk" }).x;
const ticket = (s, uid, exp) => { const t = `${uid}.${exp}`; return `${t}.${crypto.sign(null, Buffer.from("dvoie-cloud:" + t), key(s)).toString("base64url")}`; };

module.exports = { seed, pub, ticket };
