// Терміновість пушів про спільні записи. Без сервера: node functions/test/urgent.test.js
const { noteUrgent } = require("../urgent");
const n = (kind, al) => (al === undefined ? { kind } : { kind, al });
const T = [
  ["нове", true, null, n("note")], ["правка нотатки", false, n("note", false), n("note", false)], ["видалена нотатка", false, n("note", false), null],
  ["нагадування змінено", true, n("reminder", true), n("reminder", true)], ["нагадування видалено", true, n("reminder", true), null],
  ["нагадування стало нотаткою", true, n("reminder", true), n("note", false)], ["нотатка стала нагадуванням", true, n("note", false), n("reminder", true)],
  ["галочка у звичайному списку", false, n("list", false), n("list", false)], ["список: час перенесли", true, n("list", true), n("list", true)],
  ["список: час прибрали", true, n("list", true), n("list", false)], ["список: час додали", true, n("list", false), n("list", true)],
  ["список старої версії", true, n("list"), n("list")],
];
let bad = 0;
for (const [name, want, a, b] of T) { const ok = noteUrgent(a, b) === want; if (!ok) bad++; console.log(ok ? "OK  " : "FAIL", name); }
process.exit(bad ? 1 : 0);
