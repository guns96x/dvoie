// Локальний сервер Firebase, що видає перепустки до СПРАВЖНЬОГО Cloudflare: люди вигадані, база й вхід — тут, файли й живий зв'язок — там.
// Ключ — зі сховища Google просто в пам'ять процесу: ні на диск, ні на екран. Запуск: node tools/e2e/real.mjs (JDK 21 у JAVA_HOME)
import { execSync, spawn } from "node:child_process";
const p = "--project dvoie-chat-1611", key = execSync(`firebase functions:secrets:access CLOUD_KEY ${p}`, { encoding: "utf8", stdio: ["ignore", "pipe", "ignore"] }).trim();
if (Buffer.from(key, "base64url").length !== 32) throw new Error("ключ не прочитався");
spawn(`firebase emulators:start --only auth,firestore,storage,functions ${p}`, { shell: true, stdio: "inherit", env: { ...process.env, CLOUD_PROBE: key } }).on("exit", (c) => process.exit(c ?? 1));
