package ua.dvoie.chat

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import ua.dvoie.chat.data.Groups
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo
import java.io.File
import java.security.MessageDigest
import kotlin.random.Random

/**
 * «Ніч хаосу» (tools/e2e/chaos.sh, docs/TESTING.md): людина багато й безладно пише, а процес тим часом убивають, мережа зникає,
 * застосунок іде у фон. Убили — служба запускається знову й продовжує з наступної дії (номер лежить у prefs).
 * Наприкінці кожен щокілька секунд пише files/chaos.json — що в нього в чаті; порівнює tools/e2e/chaos_cmp.py. Лише debug.
 */
object Chaos {
    private val bg = CoroutineScope(Dispatchers.IO)
    private fun sp(c: Context) = c.getSharedPreferences("chaos", 0)

    /** chaos <зерно> <скільки дій> <чат> <роль 0..2> [kill=%] [net=%] [bg=%] [leave=1] */
    suspend fun run(ctx: Context, a: List<String>, chat: String, log: (String) -> Unit) {
        val seed = a[1].toLong(); val n = a[2].toInt(); val role = a[4].toInt()
        fun opt(k: String, d: Int) = a.firstOrNull { it.startsWith("$k=") }?.substringAfter('=')?.toInt() ?: d
        val kill = opt("kill", 4); val net = opt("net", 4); val bgp = opt("bg", 4); val leave = opt("leave", 0) == 1
        val key = "$seed.${opt("run", 0)}.$chat"; val p = sp(ctx)
        val ledger = File(ctx.filesDir, "chaos.ledger")
        if (!p.contains(key)) ledger.delete()
        File(ctx.filesDir, "chaos.json").delete()
        var third = false   // чи є зараз для мене третій у групі: без нього повідомлення йому й не шлемо
        fun note(kind: String, id: String, x: String) = ledger.appendText(JSONObject().put("k", kind).put("id", id).put("x", x).put("m", third).toString() + "\n")
        var gone = false
        log("     хаос: зерно $seed, роль $role, з дії ${p.getInt(key, 0)} до $n")
        if (leave && role == 0 && !p.contains(key)) p.edit().putString("third", Groups.membersOf(chat).first { it.username == "cat" }.uid).commit()
        for (i in p.getInt(key, 0) until n) {
            val r = Random(seed * 1_000_003L + role * 7919L + i)
            p.edit().putInt(key, i + 1).commit()
            if (r.nextInt(100) < kill) { val d = r.nextLong(0, 700); Thread { Thread.sleep(d); android.util.Log.i("E2E", "хаос: вбивство на дії $i"); android.os.Process.killProcess(android.os.Process.myPid()) }.start() }
            if (r.nextInt(100) < net) { val d = r.nextLong(1000, 20_000); bg.launch { Repo.fs.disableNetwork().await(); delay(d); Repo.fs.enableNetwork() } }
            if (r.nextInt(100) < bgp) { val d = r.nextLong(2000, 9000); bg.launch { Repo.pauseSync(); delay(d); Repo.startSync() } }
            val c = Repo.dao.chat(chat)
            if (leave && role == 2 && i == n / 2) { delay(2500); runCatching { Groups.leave(chat) }.onFailure { log("     вийти: $it") }; note("leave", "", "${System.currentTimeMillis()}") }
            if (leave && role == 0 && i > n * 6 / 10 && c != null) comeBack(chat, log)
            if (c == null || c.isGroup && !Groups.active(c)) { gone = true; delay(400); continue }
            if (gone) { gone = false; note("back", "", "${System.currentTimeMillis()}") }
            if (leave && role != 2) third = Groups.members(c).any { it.username == "cat" }
            runCatching { op(ctx, chat, r, "c$seed.$role.$i", ::note) }.onFailure { log("     дія $i: $it") }
            delay(r.nextLong(60, 450))
        }
        log("     дії скінчились")
        while (!File(ctx.filesDir, "chaos.stop").exists()) {
            runCatching {
                Repo.fs.enableNetwork(); Repo.startSync()
                if (leave && role == 0) comeBack(chat, log)
                withTimeoutOrNull(8_000) { Repo.markRead(chat).join() }
                dump(ctx, chat)
            }.onFailure { log("     знімок: $it") }
            delay(2500)
        }
        File(ctx.filesDir, "chaos.stop").delete()
    }

    private var missing = 0L
    /** Третій вийшов — перший його повертає (мережі може не бути: спробуємо на наступній дії). */
    private suspend fun comeBack(chat: String, log: (String) -> Unit) {
        val who = sp(Repo.app).getString("third", null) ?: return
        if (Groups.membersOf(chat).any { it.uid == who }) { missing = 0L; return }
        // людина не повертає іншого тієї ж миті: спершу хай його «вийти» дійде до сервера
        if (missing == 0L) missing = System.currentTimeMillis()
        if (System.currentTimeMillis() - missing < 6_000) return
        runCatching { withTimeoutOrNull(10_000) { Groups.add(chat, listOf(Repo.fetchProfile(who)!!)) } }.onFailure { log("     повернути: $it") }
    }

    private suspend fun op(ctx: Context, chat: String, r: Random, tag: String, note: (String, String, String) -> Unit) {
        val d = Repo.dao
        suspend fun recent(own: Boolean) = d.lastIn(chat, 40).filter { it.type != "sys" && it.sendAt == 0L && (!own || it.fromMe && it.type == "text" && it.status >= 0) }.let { if (it.isEmpty()) null else it[r.nextInt(it.size)] }
        /** Рядок з'явився в базі — відтепер загубити його не можна. */
        suspend fun saved(t: String) { withTimeoutOrNull(4_000) { while (true) { d.lastIn(chat, 60).firstOrNull { it.text == t && it.fromMe }?.let { note("text", it.id, t); return@withTimeoutOrNull }; delay(20) } } }
        when (r.nextInt(100)) {
            in 0..49 -> { Repo.sendText(chat, tag, null); saved(tag) }
            in 50..61 -> recent(false)?.let { Repo.react(it, listOf("❤️", "😂", "👍", "🔥")[r.nextInt(4)]) }
            in 62..71 -> recent(true)?.let { Repo.edit(it, "$tag ✎"); note("edit", it.id, "$tag ✎") }
            in 72..77 -> recent(true)?.let { note("del", it.id, ""); Repo.delete(it, true) }
            in 78..87 -> { val big = r.nextInt(4) == 0; Repo.sendMedia(chat, Uri.fromFile(picture(ctx, r, tag, big)), "image", null) }
            in 88..93 -> { Repo.sendText(chat, tag, null, sendAt = System.currentTimeMillis() + r.nextLong(2000, 15_000)); saved(tag) }
            else -> { Repo.sendText(chat, tag, recent(false)?.id); saved(tag) }
        }
    }

    /** Мале фото їде прямо в повідомленні, велике (шум) — через сховище. */
    private fun picture(ctx: Context, r: Random, tag: String, big: Boolean): File {
        val s = if (big) 900 else 240
        val px = IntArray(s * s) { if (big) r.nextInt() or (0xFF shl 24) else 0xFF000000.toInt() or (tag.hashCode() + it / s) }
        val f = File(ctx.cacheDir, "chaos_$tag.jpg")
        f.outputStream().use { android.graphics.Bitmap.createBitmap(px, s, s, android.graphics.Bitmap.Config.ARGB_8888).compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, it) }
        return f
    }

    private fun md5(p: String?) = p?.let { File(it) }?.takeIf { it.exists() }?.let { MessageDigest.getInstance("MD5").digest(it.readBytes()).joinToString("") { b -> "%02x".format(b) } }

    private suspend fun dump(ctx: Context, chat: String) {
        val me = Repo.uid!!; val c = Repo.dao.chat(chat); val peer = c?.peerUid
        val rows = JSONArray()
        Repo.dao.lastIn(chat, 5000).filter { it.type != "sys" }.reversed().forEach { m ->
            val rx = sortedMapOf<String, String>()
            m.reactionMine?.let { rx[me] = it }
            if (c?.isGroup == true) rx.putAll(Groups.reactions(m.rx)) else m.reactionPeer?.let { rx[peer!!] = it }
            rows.put(JSONObject().put("id", m.id).put("by", if (m.fromMe) me else m.sender ?: peer).put("type", m.type).put("text", m.text ?: "").put("ts", m.ts)
                .put("edited", m.edited).put("rx", rx.entries.joinToString(" ") { it.key.take(5) + it.value }).put("st", m.status).put("re", m.replyTo ?: "")
                .put("file", if (m.type == "image") md5(m.localPath) ?: "немає" else "").put("dl", m.dl).put("mine", m.fromMe))
        }
        val inbox = runCatching { Repo.fs.collectionGroup("messages").whereEqualTo("to", me).get(com.google.firebase.firestore.Source.SERVER).await().size() }.getOrDefault(-1)
        val o = JSONObject().put("me", me).put("at", System.currentTimeMillis()).put("rows", rows).put("inbox", inbox)
            .put("dying", ctx.getSharedPreferences("dying", 0).all.size).put("held", Repo.dao.heldCount(chat))
            .put("unsent", Repo.dao.lastIn(chat, 5000).count { it.fromMe && it.status < 1 }).put("active", c != null && (!c.isGroup || Groups.active(c)))
            .put("members", if (c?.isGroup == true) Groups.members(c).map { it.uid.take(5) + it.role }.sorted().joinToString(" ") else "")
        val t = File(ctx.filesDir, "chaos.tmp"); t.writeText(o.toString()); t.renameTo(File(ctx.filesDir, "chaos.json"))
    }
}
