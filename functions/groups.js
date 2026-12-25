// Вихід видаленого акаунта з груп (викликає щоденна cleanupDeleted в index.js; перевірка — test/groups.test.js).
// Застосунок (з версії після 2.15.2) сам виходить із груп перед видаленням (з розсилкою «вийшов»); це — запобіжник для старих версій і
// випадків без мережі: інакше «мертвий» учасник лишається в складі, власником або адміном.
const { FieldValue } = require("firebase-admin/firestore");

/** Прибрати [uid] з усіх груп: склад, адміни, власник (спадкоємець — перший адмін, інакше перший учасник), порожню групу — видалити. */
async function leaveAllGroups(db, uid) {
  const snap = await db.collection("groups").where("members", "array-contains", uid).get();
  const res = { left: 0, deleted: 0 };
  for (const doc of snap.docs) {
    const what = await db.runTransaction(async (tr) => {
      const cur = await tr.get(doc.ref);
      if (!cur.exists) return null;
      const d = cur.data();
      const members = (d.members || []).filter((u) => u !== uid);
      if (members.length === 0) { tr.delete(doc.ref); return "deleted"; }
      let admins = (d.admins || []).filter((u) => u !== uid && members.includes(u));
      const upd = { members };
      if (d.owner === uid) {
        upd.owner = admins[0] || members[0];
        if (!admins.includes(upd.owner)) admins = [...admins, upd.owner];
      }
      upd.admins = admins;
      // службові мапи статусів (прочитано, доставлено, друкує, дія) — без цього учасника
      for (const f of ["read", "readAt", "dlv", "typing", "act"]) {
        if (d[f] && typeof d[f] === "object" && uid in d[f]) upd[`${f}.${uid}`] = FieldValue.delete();
      }
      tr.update(doc.ref, upd);
      return "left";
    });
    if (what) res[what]++;
    // недоставлені конверти цьому учасникові — одразу (інакше лежали б до щоденного прибирання за 30 днів)
    const env = await doc.ref.collection("messages").where("to", "==", uid).limit(500).get();
    if (!env.empty) { const b = db.batch(); env.docs.forEach((e) => b.delete(e.ref)); await b.commit(); }
  }
  return res;
}

module.exports = { leaveAllGroups };
