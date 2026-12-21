// Видалення акаунта (вимога Google Play): викликає щоденна cleanupDeleted (index.js); перевірка — test/account.test.js.
// Запит — users/{uid}/private/delete_request {deleteRequested: true}, його кладе застосунок (Repo.requestAccountDeletion).
const { leaveAllGroups } = require("./groups");

/** Людина повернулась після запиту: увійшла знову — отже користується, і стирати акаунт уже не можна.
 *  Порівнюємо серверні години (документ і вхід), а не `ts` із телефона. */
async function cameBack(auth, uid, reqSnap) {
  try {
    const u = await auth.getUser(uid);
    const last = Date.parse(u.metadata.lastSignInTime || "") || 0;
    return last > reqSnap.updateTime.toMillis();
  } catch (e) {
    if (e.code === "auth/user-not-found") return false;
    throw e;   // не знаємо — краще повторити наступної доби, ніж стерти чужий живий акаунт
  }
}

/** Стерти все, що сервер знає про людину. Будь-який збій — помилка: запит лишається, і наступної доби повторимо (усі кроки повторювані).
 *  Повертає "deleted" або "kept" (людина повернулась — запит знято). */
async function deleteAccount({ db, auth, bucket }, reqSnap) {
  const userRef = reqSnap.ref.parent.parent;
  const uid = userRef.id;
  if (await cameBack(auth, uid, reqSnap)) {
    // застосунок звільнив нікнейм разом із запитом — повертаємо, якщо його ще ніхто не зайняв
    const nick = (await userRef.get()).get("usernameLower");
    if (nick) await db.doc(`usernames/${nick}`).create({ uid }).catch((e) => { if (e.code !== 6) throw e; });   // 6 — уже є
    await reqSnap.ref.delete();
    return "kept";
  }

  await leaveAllGroups(db, uid);
  // Нікнейм — лише свій: застосунок звільняє його одразу, і до ночі його вже міг зайняти хтось інший
  const names = await db.collection("usernames").where("uid", "==", uid).get();
  const mails = await db.collection("emails").where("uid", "==", uid).get();
  await Promise.all([...names.docs, ...mails.docs].map((d) => d.ref.delete()));
  // Мережа Dvoie: ключ відправника для шлюзу
  const mo = await db.doc(`meshOwners/${uid}`).get();
  if (mo.exists) { await db.doc(`meshKeys/${mo.get("kid")}`).delete(); await mo.ref.delete(); }
  // Фото профілю: {uid}.jpg (старий вигляд) і {uid}_<час>.jpg
  const [files] = await bucket.getFiles({ prefix: `avatars/${uid}` });
  const own = files.filter((f) => f.name === `avatars/${uid}.jpg` || f.name.startsWith(`avatars/${uid}_`));
  await Promise.all(own.map((f) => f.delete({ ignoreNotFound: true })));
  // Вхід — до профілю й запиту: якщо не вийде, запит лишиться і вночі спробуємо ще раз
  await auth.deleteUser(uid).catch((e) => { if (e.code !== "auth/user-not-found") throw e; });
  const priv = await userRef.collection("private").get();
  const batch = db.batch();
  priv.docs.forEach((d) => batch.delete(d.ref));
  batch.delete(userRef);
  await batch.commit();
  return "deleted";
}

module.exports = { deleteAccount };
