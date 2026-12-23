package ua.dvoie.chat

import android.os.Bundle
import ua.dvoie.chat.ui.screen
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import com.google.firebase.auth.auth
import ua.dvoie.chat.ui.AppDrawer
import ua.dvoie.chat.ui.DvoieTheme
import ua.dvoie.chat.ui.LocalChat

/** Лише для налагодження: бокове меню без входу в акаунт (у релізну збірку не потрапляє). */
class DebugDrawerActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Локальний сервер (docs/TESTING.md): вхід тестовим акаунтом <ім'я>@dvoie.test, профіль @<ім'я>, далі звичайний застосунок
        intent.getStringExtra("emuuser")?.let { n ->
            if (!DvoieApp.emu) { android.util.Log.e("EMU", "немає files/emu — застосунок дивиться в продакшн, вхід скасовано"); finish(); return }
            // не на головному потоці: колбеки Firebase приходять саме туди
            Thread {
                val err = kotlinx.coroutines.runBlocking {
                    runCatching {
                        val a = com.google.firebase.Firebase.auth
                        val email = "$n@dvoie.test"; val pw = "local-$n-pass"
                        runCatching { a.signInWithEmailAndPassword(email, pw).await() }
                            .recoverCatching { a.createUserWithEmailAndPassword(email, pw).await() }.getOrThrow()
                        ua.dvoie.chat.data.Repo.saveProfile(intent.getStringExtra("emuname") ?: n.replaceFirstChar { it.uppercase() }, n)
                    }.fold({ it }, { it.toString() })
                }
                android.util.Log.i("EMU", "emuuser $n: ${err ?: "OK"}")
                runOnUiThread {
                    ua.dvoie.chat.ui.Agreement.accept(this)
                    startActivity(android.content.Intent(this, MainActivity::class.java))
                    finish()
                }
            }.start()
            return
        }
        // Наскрізний сценарій з files/e2e.txt (docs/TESTING.md); результат — files/e2e.out
        if (intent.getBooleanExtra("e2e", false)) {
            setContent { DvoieTheme { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("E2E…") } } }
            Thread {
                kotlinx.coroutines.runBlocking { runCatching { E2E.run(this@DebugDrawerActivity) }.onFailure { android.util.Log.e("E2E", "збій", it) } }
                runOnUiThread { finish() }
            }.start()
            return
        }
        if (intent.getBooleanExtra("sigtest", false)) {
            // Самоперевірка Signal на справжньому Android: нативна бібліотека, сховище, листування двох «телефонів».
            val log = StringBuilder()
            runCatching {
                ua.dvoie.chat.signal.Sig.init(this)
                log.append("Sig.ready=").append(ua.dvoie.chat.signal.Sig.ready).append("; ")
                log.append("bundle=").append(ua.dvoie.chat.signal.Sig.bundleMap().keys).append("; ")
                val a = ua.dvoie.chat.signal.SignalEngine(ua.dvoie.chat.signal.Store(ua.dvoie.chat.signal.StoreData.create()) {})
                val b = ua.dvoie.chat.signal.SignalEngine(ua.dvoie.chat.signal.Store(ua.dvoie.chat.signal.StoreData.create()) {})
                val m1 = a.encrypt("b", "привіт".toByteArray(), b.bundle())
                log.append("b got: ").append(String(b.decrypt("a", m1.first, m1.second))).append("; ")
                val r1 = b.encrypt("a", "і тобі".toByteArray(), null)
                log.append("a got: ").append(String(a.decrypt("b", r1.first, r1.second))).append("; ")
                log.append("safety equal: ").append(a.safetyNumber("a", "b") == b.safetyNumber("b", "a")).append("; ")
                log.append("SIGTEST OK")
            }.onFailure { log.append("SIGTEST FAIL: ").append(it.stackTraceToString().take(1500)) }
            android.util.Log.i("SIGTEST", log.toString())
            finish(); return
        }
        ua.dvoie.chat.ui.GoogleLogin.simulateHang = intent.getBooleanExtra("loginhang", false)   // вхід: система «не відповідає» (Xiaomi, Android 17)
        // loginghost — за 8 с після старту фокус забирає прозоре вікно, яке нічого не показує й не відповідає; закриває його «Назад»
        if (intent.getBooleanExtra("loginghost", false)) window.decorView.postDelayed({
            if (!isFinishing) android.app.Dialog(this, android.R.style.Theme_Translucent_NoTitleBar).apply { setContentView(android.view.View(context)); window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND) }.show()
        }, 8_000)
        if (intent.getBooleanExtra("fake", false)) {
            // Імітуємо увійденого користувача з фото та чатом — як на справжньому телефоні.
            @Suppress("UNCHECKED_CAST")
            val f = ua.dvoie.chat.data.Repo::class.java.getDeclaredField("_me").apply { isAccessible = true }.get(ua.dvoie.chat.data.Repo)
                as kotlinx.coroutines.flow.MutableStateFlow<ua.dvoie.chat.data.Repo.Profile?>
            // en — англійські імена й тексти (скриншоти для англійської сторінки Play); sealhash — печатка співрозмовника
            // на одному повідомленні (картинку попередньо кладуть у files/seals/<хеш>.webp)
            val en = intent.getBooleanExtra("en", false)
            val sealHash = intent.getStringExtra("sealhash")
            f.value = ua.dvoie.chat.data.Repo.Profile("me", if (en) "Paul" else "Павло", "pavlo", "https://picsum.photos/id/64/300", "", listOf("https://picsum.photos/id/64/300"))
            kotlinx.coroutines.runBlocking {
                ua.dvoie.chat.data.Repo.dao.upsertChat(ua.dvoie.chat.data.Chat("a_b", "peer", if (en) "Oksana" else "Оксана", "oksana", "https://picsum.photos/id/65/300", "AAAA"))
                val now = System.currentTimeMillis()
                if (intent.getBooleanExtra("notes", false)) {   // зразки своїх нотаток для знімків
                    val h = 3_600_000L; val day = 24 * h
                    fun n(id: String, kind: String, j: String) = ua.dvoie.chat.data.Note("demo$id", kind, now - id.toInt() * h, j)
                    listOf(
                        n("1", "reminder", """{"text":"Забрати посилку на пошті","at":${now + 2 * h}}"""),
                        n("2", "reminder", """{"text":"Полити вазони","at":${now - 3 * day},"rep":"d"}"""),
                        n("3", "reminder", """{"text":"День народження мами","at":${now + 12 * day},"rep":"y"}"""),
                        n("4", "list", """{"title":"На вихідні","items":[{"t":"Молоко","d":true},{"t":"Хліб","d":false},{"t":"Яйця","d":false}]}"""),
                        n("5", "note", """{"title":"Розміри штор","text":"Спальня 160×240, вітальня 280×250.\nКолір — льон.","pin":true}"""),
                        n("6", "note", """{"title":"Wi-Fi на дачі: на наклейці під роутером","text":""}"""),
                        n("7", "reminder", """{"text":"Подзвонити майстру","at":${now - 2 * day}}"""),
                    ).forEach { ua.dvoie.chat.data.Notes.put(it) }
                }
                val M = ua.dvoie.chat.data.Msg::class
                val dao = ua.dvoie.chat.data.Repo.dao
                val texts = if (en) listOf(
                    false to "Hi! How's your day?", true to "Fine, super busy at work 😅", false to "Could you grab some bread on the way?",
                    true to "Sure, and I'll get milk too", false to "❤️", true to "Movie tonight? I found something new we've wanted to watch",
                    false to "Yes! I'll make popcorn 🍿", true to "Great, I'll be there at 7 pm", false to "Can't wait 😘")
                else listOf(
                    false to "Привіт! Як день?", true to "Нормально, на роботі завал 😅", false to "Купиш хліба по дорозі?",
                    true to "Так, і молока візьму", false to "❤️", true to "Ввечері кіно? Є ідея подивитись щось нове, давно хотіли",
                    false to "Давай! Я зроблю попкорн 🍿", true to "Супер, буду о 19:00", false to "Чекаю 😘")
                texts.forEachIndexed { i, (me, t) ->
                    dao.insert(ua.dvoie.chat.data.Msg("m$i", "a_b", me, "text", t, now - (texts.size - i) * 4 * 60_000L,
                        if (me) (if (i < 6) 3 else 2) else 1, replyTo = if (i == 3) "m2" else null,
                        reactionPeer = if (i == 5) "❤️" else null, seen = true,
                        sealPeer = if (i == 7) sealHash else null))
                }
                @Suppress("UNUSED_VARIABLE") val unused = M
                // Голосове й ще кілька розмов — щоб список і чат виглядали як живі
                val voice = java.io.File(filesDir, "fake.ogg").apply { writeBytes(byteArrayOf(0)) }.path   // файл «є» — без кільця завантаження
                dao.insert(ua.dvoie.chat.data.Msg("v1", "a_b", false, "voice", null, now - 90_000L, 1, localPath = voice, durationMs = 14_000,
                    waveform = "0369cfilorux0369cfilorux0369cfilorux0369cfilorux".take(48), played = false, seen = true))
                dao.insert(ua.dvoie.chat.data.Msg("v2", "a_b", true, "voice", null, now - 60_000L, 3, localPath = voice, durationMs = 6_000,
                    waveform = "aaabbbcccdddeeefffggghhhiiijjjkkklllmmmnnnooopppq".take(48), played = true, seen = true))
                val others = if (en) listOf(
                    Triple("c_mama", "Mom", 91) to listOf(false to "Call me when you're free", false to "I baked a pie"),
                    Triple("c_andriy", "Andrew", 177) to listOf(true to "Could you send me the documents?", false to "Ok, tonight"),
                    Triple("c_work", "Work · team", 1027) to listOf(false to "The meeting moved to 10:00", false to "Don't forget the report"),
                    Triple("c_iryna", "Iryna", 338) to listOf(true to "Thanks for your help!", false to "Anytime"),
                ) else listOf(
                    Triple("c_mama", "Мама", 91) to listOf(false to "Зателефонуй, як будеш вільний", false to "Я спекла пиріг"),
                    Triple("c_andriy", "Андрій", 177) to listOf(true to "Скинь, будь ласка, документи", false to "Ок, ввечері"),
                    Triple("c_work", "Робота · команда", 1027) to listOf(false to "Зустріч перенесли на 10:00", false to "Не забудьте звіт"),
                    Triple("c_iryna", "Ірина", 338) to listOf(true to "Дякую за допомогу!", false to "Звертайся"),
                )
                others.forEachIndexed { k, (meta, msgs) ->
                    val (id, name, pic) = meta
                    dao.upsertChat(ua.dvoie.chat.data.Chat(id, "u_$id", name, id, "https://picsum.photos/id/$pic/300", "AAAA"))
                    msgs.forEachIndexed { i, (me, t) ->
                        dao.insert(ua.dvoie.chat.data.Msg("${id}_$i", id, me, "text", t, now - (k + 1) * 3_600_000L + i * 60_000L,
                            if (me) 3 else 1, seen = !(k == 0 || k == 2)))
                    }
                }
            }
        }
        // say — у чат saychat (типово «Мама») за 6 с надходить повідомлення: для запису промовідео
        intent.getStringExtra("say")?.let { say ->
            val chat = intent.getStringExtra("saychat") ?: "c_mama"
            intent.getStringExtra("sayname")?.let { nm ->   // окремий чистий чат: ім'я й фото (шлях до файлу)
                kotlinx.coroutines.runBlocking {
                    ua.dvoie.chat.data.Repo.dao.upsertChat(ua.dvoie.chat.data.Chat(chat, "u_$chat", nm, chat, intent.getStringExtra("sayphoto") ?: "", "AAAA"))
                    intent.getStringExtra("sayprev")?.let { pr ->   // моє попереднє повідомлення
                        ua.dvoie.chat.data.Repo.dao.insert(ua.dvoie.chat.data.Msg("sayprev", chat, true, "text", pr, System.currentTimeMillis() - 1_500_000L, 3, seen = true))
                    }
                }
            }
            android.os.Handler(mainLooper).postDelayed({
                kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                    ua.dvoie.chat.data.Repo.dao.insert(ua.dvoie.chat.data.Msg("say${System.currentTimeMillis()}", chat, false, "text", say,
                        System.currentTimeMillis(), 1, seen = true))
                }
            }, 6000)
        }
        // Без інтернету: два мої повідомлення йдуть мережею Dvoie (позначка в бульбашці — за файлом конверта)
        if (intent.getBooleanExtra("meshtest", false)) kotlinx.coroutines.runBlocking {
            val dao = ua.dvoie.chat.data.Repo.dao; val now = System.currentTimeMillis()
            val en = intent.getBooleanExtra("en", false)
            val own = java.io.File(filesDir, "mesh/own").apply { mkdirs() }
            listOf(
                Triple(false, "Де ти? Світла й зв'язку немає", "Where are you? No power, no signal here"),
                Triple(true, "Я вдома, зі мною все добре ❤️", "I'm home, everything's fine ❤️"),
                Triple(true, "Буду чекати тебе біля метро о 18:00", "I'll wait for you by the station at 6 pm"),
            ).forEachIndexed { i, (me, uk, eng) ->
                dao.insert(ua.dvoie.chat.data.Msg("MESH$i", "a_b", me, "text", if (en) eng else uk, now - (3 - i) * 15_000L, if (me) 0 else 1, seen = true))
                if (me) java.io.File(own, "MESH$i.json").writeText("{}")
            }
        }
        // Група «Родина» з 4 учасниками: імена авторів, мітки, системні рядки, реакції кількох людей (docs/GROUPS.md).
        if (intent.getBooleanExtra("grouptest", false)) kotlinx.coroutines.runBlocking {
            val G = ua.dvoie.chat.data.Groups
            val gid = "g" + "0".repeat(32)
            val list = listOf(
                ua.dvoie.chat.data.Groups.Member("me", "Павло", "pavlo", "https://picsum.photos/id/64/300", "owner", "Тато"),
                ua.dvoie.chat.data.Groups.Member("u1", "Оксана", "oksana", "https://picsum.photos/id/65/300", "admin", "Мама"),
                ua.dvoie.chat.data.Groups.Member("u2", "Аня", "anya", "https://picsum.photos/id/91/300"),
                ua.dvoie.chat.data.Groups.Member("u3", "Бабуся Ніна", "nina", null),
            )
            val dao = ua.dvoie.chat.data.Repo.dao
            dao.upsertChat(ua.dvoie.chat.data.Chat(gid, "", "Родина", "", null, "", kind = 1, members = G.toJson(list), role = "owner"))
            val now = System.currentTimeMillis()
            fun M(id: String, from: String?, t: String, ago: Long, type: String = "text", rx: String? = null) =
                ua.dvoie.chat.data.Msg(id, gid, from == null, type, t, now - ago, if (from == null) 3 else 1, seen = true, sender = from, rx = rx)
            listOf(
                M("G0", null, "Ви створили групу «Родина»", 3_600_000, "sys"),
                M("G1", "u1", "Всім привіт! Тепер у нас є своя група 🏡", 3_000_000),
                M("G2", "u1", "Хто сьогодні на вечерю?", 2_950_000),
                M("G3", "u2", "Я буду о 19:00", 2_400_000, rx = "{\"u1\":\"❤️\",\"u3\":\"❤️\"}"),
                M("G4", null, "Я теж, куплю хліба", 1_800_000),
                M("G5", "u3", "А я спечу пиріг 🥧", 1_200_000, rx = "{\"u1\":\"😍\",\"u2\":\"😍\"}"),
                M("G6", null, "Оксана додала: Аня", 900_000, "sys"),
                M("G7", "u2", "Дякую, що додали!", 600_000),
            ).forEach { dao.insert(it) }
        }
        // Закріплені: три повідомлення в чаті a_b (панель угорі, список, підтвердження відкріплення).
        if (intent.getBooleanExtra("pintest", false)) {
            ua.dvoie.chat.ui.Prefs.setPin("a_b", null)
            listOf("m1", "m3", "v1").forEach { ua.dvoie.chat.ui.Prefs.setPinned("a_b", it, true) }
        }
        // Коди: основний 1111, під примусом 2222, стирання 3333; застосунок заблоковано (2222 → порожньо, 1111 → усе повертається, 3333 → стерто)
        if (intent.getBooleanExtra("duresstest", false)) {
            ua.dvoie.chat.ui.AppLock.setPin("1111")
            ua.dvoie.chat.ui.AppLock.setDuress("2222")
            ua.dvoie.chat.ui.AppLock.setWipe("3333")
            ua.dvoie.chat.ui.AppLock.locked.value = true
        }
        ua.dvoie.chat.ui.Aurora.noHaze = intent.getBooleanExtra("nohaze", false)
        ua.dvoie.chat.ui.Aurora.noShadow = intent.getBooleanExtra("noshadow", false)
        ua.dvoie.chat.ui.Aurora.debugSilent = intent.getBooleanExtra("silent", false)
        if (intent.getBooleanExtra("long", false)) kotlinx.coroutines.runBlocking {
            // Довгий чат: 600 повідомлень за ~4 місяці, кожне 12-те — фото (згенероване) з мініатюрою
            val dao = ua.dvoie.chat.data.Repo.dao
            val now = System.currentTimeMillis()
            val dir = java.io.File(filesDir, "dbg").apply { mkdirs() }
            for (i in 0 until 600) {
                val ts = now - 3_600_000L * 2 - (600 - i) * 5L * 3_600_000L
                val me = i % 3 == 0
                if (i % 12 == 5) {
                    val f = java.io.File(dir, "p$i.jpg")
                    if (!f.exists()) {
                        val bmp = android.graphics.Bitmap.createBitmap(1200, 900, android.graphics.Bitmap.Config.ARGB_8888)
                        val cv = android.graphics.Canvas(bmp)
                        val hue = (i * 37 % 360).toFloat()
                        cv.drawColor(android.graphics.Color.HSVToColor(floatArrayOf(hue, 0.55f, 0.8f)))
                        val pt = android.graphics.Paint().apply { color = android.graphics.Color.WHITE; textSize = 160f }
                        cv.drawText("#$i", 80f, 520f, pt)
                        f.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, it) }
                        val th = android.graphics.Bitmap.createScaledBitmap(bmp, 40, 30, true)
                        val bo = java.io.ByteArrayOutputStream(); th.compress(android.graphics.Bitmap.CompressFormat.JPEG, 60, bo)
                        java.io.File(dir, "p$i.th").writeText(android.util.Base64.encodeToString(bo.toByteArray(), android.util.Base64.NO_WRAP))
                    }
                    dao.insert(ua.dvoie.chat.data.Msg("L$i", "a_b", me, "image", null, ts, 3, localPath = f.path, width = 1200, height = 900,
                        thumb = java.io.File(dir, "p$i.th").readText(), seen = true))
                } else if (i % 12 == 9) {
                    // кружечки — як у живих чатах (кожен видимий має прев'ю-відтворення; заміри плавності, GUIDE → «Плавність»)
                    val rv = java.io.File(dir, "round.mp4")
                    if (!rv.exists() || rv.length() < 1000) runCatching { makeTestVideo(rv) }
                    dao.insert(ua.dvoie.chat.data.Msg("L$i", "a_b", me, "round", null, ts, 3, localPath = rv.path, mime = "video/mp4",
                        width = 480, height = 480, durationMs = 6000, seen = true, played = true))
                } else dao.insert(ua.dvoie.chat.data.Msg("L$i", "a_b", me, "text", "Повідомлення №$i — трохи тексту, щоб стрічка була схожа на справжню", ts, 3, seen = true))
            }
        }
        intent.getIntExtra("theme", -1).takeIf { it >= 0 }?.let { ua.dvoie.chat.ui.Prefs.theme.intValue = it }
        intent.getStringExtra("skin")?.let { ua.dvoie.chat.ui.Skins.set(it) }
        intent.getIntExtra("accent", -1).takeIf { it >= 0 }?.let { ua.dvoie.chat.ui.Looks.accent.intValue = it }   // колір акценту: 0 — свій у стилю
        // перевірка автовидалення: у чаті a_b повідомлення старші за вказані хвилини мають зникнути
        intent.getIntExtra("ttlmin", -1).takeIf { it >= 0 }?.let {
            ua.dvoie.chat.ui.ChatSafety.applyTtl("a_b", it * 60_000L)
            kotlinx.coroutines.runBlocking { ua.dvoie.chat.data.Repo.purgeExpired() }
        }
        if (intent.getBooleanExtra("savetest", false)) kotlinx.coroutines.runBlocking {
            // Голосове й документ із файлами на телефоні — щоб перевірити «Зберегти на телефон»
            val dir = java.io.File(filesDir, "dbg").apply { mkdirs() }
            val v = java.io.File(dir, "voice.ogg").apply { if (!exists()) writeBytes(ByteArray(4096) { (it % 251).toByte() }) }
            val d = java.io.File(dir, "doc.pdf").apply { if (!exists()) writeText("%PDF-1.4\n% Dvoie test\n") }
            val now = System.currentTimeMillis()
            ua.dvoie.chat.data.Repo.dao.insert(ua.dvoie.chat.data.Msg("SV1", "a_b", false, "voice", null, now - 60_000, 1,
                localPath = v.path, mime = "audio/ogg", durationMs = 4000, seen = true))
            // фото для перевірки редактора
            val img = java.io.File(dir, "edit_src.jpg").apply {
                if (!exists()) {
                    val bmp = android.graphics.Bitmap.createBitmap(1200, 900, android.graphics.Bitmap.Config.ARGB_8888)
                    val cv = android.graphics.Canvas(bmp); cv.drawColor(0xFF3A6EA5.toInt())
                    val pt = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE; textSize = 120f }
                    cv.drawText("Номер АА 1234 ВВ", 90f, 470f, pt)
                    outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
                }
            }
            ua.dvoie.chat.data.Repo.dao.insert(ua.dvoie.chat.data.Msg("SI1", "a_b", false, "image", null, now - 20_000, 1,
                localPath = img.path, mime = "image/jpeg", width = 1200, height = 900, seen = true))
            ua.dvoie.chat.data.Repo.dao.insert(ua.dvoie.chat.data.Msg("SD1", "a_b", false, "file", null, now - 30_000, 1,
                localPath = d.path, mime = "application/pdf", fileName = "Звіт за тиждень.pdf", fileSize = d.length(), seen = true))
        }
        if (intent.getBooleanExtra("backuptest", false)) kotlinx.coroutines.runBlocking {
            // Резервна копія туди й назад: експорт з медіа → стерти все → відновити → порівняти; плюс неправильний пароль
            val dao = ua.dvoie.chat.data.Repo.dao
            val before = dao.countAll()
            val f = java.io.File(cacheDir, "bt.dvb")
            val log = StringBuilder()
            runCatching {
                ua.dvoie.chat.data.Backup.exportFile(this@DebugDrawerActivity, f, "test1234", media = true)
                log.append("export ok size=${f.length()} msgs=$before\n")
                val wrong = runCatching { f.inputStream().use { ua.dvoie.chat.data.Backup.restore(this@DebugDrawerActivity, it, "nope") } }
                log.append("wrong pw -> ${wrong.exceptionOrNull()?.message}\n")
                dao.clearMessages()
                log.append("after wipe=${dao.countAll()}\n")
                val r = f.inputStream().use { ua.dvoie.chat.data.Backup.restore(this@DebugDrawerActivity, it, "test1234") }
                log.append("restore -> $r; now=${dao.countAll()}\n")
                val withFiles = dao.page(5000, 0).count { it.localPath != null && java.io.File(it.localPath!!).exists() }
                log.append("with local files=$withFiles\n")
                // обрізаний файл не має відкриватися
                val cut = java.io.File(cacheDir, "cut.dvb"); cut.writeBytes(f.readBytes().copyOf((f.length() - 40).toInt()))
                log.append("truncated -> ${runCatching { cut.inputStream().use { ua.dvoie.chat.data.Backup.restore(this@DebugDrawerActivity, it, "test1234") } }.exceptionOrNull()?.message}\n")
            }.onFailure { log.append("FAIL ${it}\n") }
            android.util.Log.i("DvoieBackupTest", log.toString())
            java.io.File(filesDir, "backuptest.txt").writeText(log.toString())
        }
        if (intent.getBooleanExtra("showcase", false)) kotlinx.coroutines.runBlocking {
            // показовий діалог для сайту / Google Play (знімки екрана)
            val dao = ua.dvoie.chat.data.Repo.dao
            dao.upsertChat(ua.dvoie.chat.data.Chat("c_show", "peer_show", "Кохана ❤️", "kohana", "https://picsum.photos/id/1011/300", "AAAA"))
            val t = System.currentTimeMillis() - 40 * 60_000L
            val msgs = listOf(
                false to "Привіт! Ти вже вдома? 🙂", true to "Ще ні, будь за пів години", false to "Купиш хліба дорогою?",
                true to "Звісно. Ще щось треба?", false to "Молоко і щось смачненьке 😋", true to "Буде зроблено 🫡",
                false to "Люблю тебе ❤️",
            )
            msgs.forEachIndexed { i, (me, text) ->
                dao.insert(ua.dvoie.chat.data.Msg("SH$i", "c_show", me, "text", text, t + i * 3 * 60_000L, 3, seen = true,
                    reactionPeer = if (i == 5) "❤️" else null))
            }
            dao.markSeen("c_show")
        }
        if (intent.getBooleanExtra("capsuletest", false)) kotlinx.coroutines.runBlocking {
            val now = System.currentTimeMillis()
            val en = intent.getBooleanExtra("en", false)
            ua.dvoie.chat.data.Repo.dao.insert(ua.dvoie.chat.data.Msg("CAP1", "a_b", false, "text", if (en) "A secret for a week" else "Таємниця на тиждень", now - 5_000, 1,
                openAt = now + 7 * 86_400_000L))
            ua.dvoie.chat.data.Repo.dao.insert(ua.dvoie.chat.data.Msg("CAP2", "a_b", true, "text", if (en) "Happy anniversary, my love ❤️" else "З річницею, кохана ❤️", now - 3_000, 1,
                openAt = now + 40_000L))
            ua.dvoie.chat.data.Repo.dao.insert(ua.dvoie.chat.data.Msg("CAP3", "a_b", false, "text", if (en) "Opening soon!" else "Скоро відкриюсь!", now - 1_000, 1,
                openAt = now + 40_000L))
            ua.dvoie.chat.ui.Capsules.schedule(this@DebugDrawerActivity)
        }
        // Одноразові в чаті «Оксана»: вхідне з таймером 15 с, вхідне «доки не закриють», своє. Щоразу свіжі (update поверх).
        // Різні повідомлення підряд — для виділення кількох і архіву (media/ChatExport)
        // Дані попереднього тесту (exporttest / albumtest) — на добу раніше, щоб не зсували стрічку нинішнього
        fun older(vararg ids: String) = kotlinx.coroutines.runBlocking {
            val dao = ua.dvoie.chat.data.Repo.dao
            ids.forEach { id -> dao.msg(id)?.let { dao.update(it.copy(ts = System.currentTimeMillis() - 86_400_000L)) } }
        }
        if (intent.hasExtra("albumtest")) older("EX1", "EX2", "EX3", "EX4", "EX5")
        if (intent.hasExtra("exporttest")) older(*Array(8) { "ALB$it" })
        // щойно надіслане іншим тестом вклинилося б посеред альбому (він стоїть «20 с тому») і поділило його
        if (intent.hasExtra("albumtest")) older(*kotlinx.coroutines.runBlocking { ua.dvoie.chat.data.Repo.dao.lastIn("a_b", 30) }
            .filter { it.ts > System.currentTimeMillis() - 60_000 && !it.id.startsWith("ALB") }.map { it.id }.toTypedArray())
        if (intent.hasExtra("exporttest")) kotlinx.coroutines.runBlocking {
            val now = System.currentTimeMillis()
            val dao = ua.dvoie.chat.data.Repo.dao
            val dir = java.io.File(filesDir, "media").apply { mkdirs() }
            val pdf = java.io.File(dir, "doc.pdf").apply { writeBytes(ByteArray(40_000) { (it % 251).toByte() }) }
            val mp4 = java.io.File(dir, "round.mp4").apply { writeBytes(ByteArray(9_000)) }
            val jpg = java.io.File(dir, "exp.jpg")
            val bmp = android.graphics.Bitmap.createBitmap(1600, 1200, android.graphics.Bitmap.Config.ARGB_8888)
            android.graphics.Canvas(bmp).apply {
                drawPaint(android.graphics.Paint().apply { shader = android.graphics.LinearGradient(0f, 0f, 1600f, 1200f, 0xFF3D7BE0.toInt(), 0xFFE0A84A.toInt(), android.graphics.Shader.TileMode.CLAMP) })
                drawCircle(1150f, 380f, 150f, android.graphics.Paint().apply { color = android.graphics.Color.WHITE; isAntiAlias = true })
            }
            jpg.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, it) }
            listOf(
                ua.dvoie.chat.data.Msg("EX1", "a_b", false, "text", "Оце вам документи, **підпишіть** до п'ятниці: https://example.com/docs?a=1&b=2", now - 5_000, 1, seen = true),
                ua.dvoie.chat.data.Msg("EX2", "a_b", false, "file", null, now - 4_000, 1, localPath = pdf.path, mime = "application/pdf", fileName = "Договір.pdf", fileSize = pdf.length(), seen = true),
                ua.dvoie.chat.data.Msg("EX3", "a_b", false, "image", null, now - 3_000, 1, localPath = jpg.path, mime = "image/jpeg", width = 1600, height = 1200, seen = true, reactionMine = "❤️"),
                ua.dvoie.chat.data.Msg("EX4", "a_b", true, "round", null, now - 2_000, 3, localPath = mp4.path, mime = "video/mp4", width = 480, height = 480, durationMs = 4000, seen = true),
                ua.dvoie.chat.data.Msg("EX5", "a_b", true, "text", "Усе отримав, дякую <3", now - 1_000, 3, replyTo = "EX2", seen = true),
            ).forEach { if (dao.insert(it) == -1L) dao.update(it) }
        }
        // Альбоми: вхідний із 5 фото (різні пропорції) і мій із 3 — останнє ще не надіслалось
        if (intent.hasExtra("albumtest")) kotlinx.coroutines.runBlocking {
            val now = System.currentTimeMillis()
            val dao = ua.dvoie.chat.data.Repo.dao
            val dir = java.io.File(filesDir, "dbg").apply { mkdirs() }
            fun pic(n: Int, w: Int, h: Int) = java.io.File(dir, "alb$n.jpg").also { f ->
                val b = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
                android.graphics.Canvas(b).apply {
                    drawColor(android.graphics.Color.HSVToColor(floatArrayOf(n * 43f % 360, 0.5f, 0.75f)))
                    drawText("$n", w / 2f, h / 2f + 90, android.graphics.Paint().apply { color = android.graphics.Color.WHITE; textSize = 260f; textAlign = android.graphics.Paint.Align.CENTER; isAntiAlias = true })
                }
                f.outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, it) }
            }
            val sizes = listOf(1600 to 1200, 1200 to 1600, 1200 to 1200, 900 to 1600, 1600 to 900, 1600 to 1000, 1000 to 1400, 1200 to 1200)
            sizes.forEachIndexed { i, (w, h) ->
                val f = pic(i + 1, w, h); val mine = i >= 5
                val m = ua.dvoie.chat.data.Msg("ALB$i", "a_b", mine, "image", null, now - 20_000 + i * 1000, if (!mine) 1 else if (i == 7) -1 else 3,
                    localPath = f.path, mime = "image/jpeg", width = w, height = h, fileSize = f.length(), seen = true, reactionPeer = if (i == 6) "🔥" else null)
                if (dao.insert(m) == -1L) dao.update(m)
            }
        }
        if (intent.hasExtra("oncetest")) kotlinx.coroutines.runBlocking {
            val now = System.currentTimeMillis()
            val dao = ua.dvoie.chat.data.Repo.dao
            listOf(
                ua.dvoie.chat.data.Msg("ONC1", "a_b", false, "text", "Код від хвіртки 4512", now - 4_000, 1, seen = true, once = true, onceSec = 15),
                ua.dvoie.chat.data.Msg("ONC2", "a_b", false, "text", "Секрет лише для тебе 🤫", now - 3_000, 1, seen = true, once = true),
                ua.dvoie.chat.data.Msg("ONC3", "a_b", true, "text", "Моя таємниця у відповідь", now - 2_000, 2, seen = true, once = true, onceSec = 5),
            ).forEach { if (dao.insert(it) == -1L) dao.update(it) }
        }
        if (intent.getBooleanExtra("memtest", false)) kotlinx.coroutines.runBlocking {
            // «Спогади»: повідомлення рівно рік тому + показати сповіщення одразу; «Знову на зв'язку» — як від співрозмовника
            val yearAgo = java.util.Calendar.getInstance().apply { add(java.util.Calendar.YEAR, -1); set(java.util.Calendar.HOUR_OF_DAY, 19) }.timeInMillis
            ua.dvoie.chat.data.Repo.dao.insert(ua.dvoie.chat.data.Msg("MEM1", "a_b", false, "text", "Це був найкращий вечір, дякую тобі ❤️", yearAgo, 1))
            ua.dvoie.chat.ui.Memories.show(this@DebugDrawerActivity, force = true)
            ua.dvoie.chat.data.BackOnline.onReceived(this@DebugDrawerActivity, "a_b", "Оксана", 2 * 86_400_000L + 3_600_000L, System.currentTimeMillis())
        }
        if (intent.getBooleanExtra("roundtest", false)) {
            // Тестовий кружечок 6 с (480×480): кольорове коло, що рухається, — щоб перевірити відтворення під час гортання
            val f = java.io.File(java.io.File(filesDir, "dbg").apply { mkdirs() }, "round.mp4")
            Thread {
                if (!f.exists() || f.length() < 1000) runCatching { makeTestVideo(f) }.onFailure { android.util.Log.e("DBG", "video", it) }
                kotlinx.coroutines.runBlocking {
                    ua.dvoie.chat.data.Repo.dao.insert(ua.dvoie.chat.data.Msg("RT1", "a_b", false, "round", null,
                        System.currentTimeMillis() - 10_000, 1, localPath = f.path, mime = "video/mp4", width = 480, height = 480, durationMs = 6000, seen = true))
                    // другий кружечок — перевірити автовідтворення підряд
                    ua.dvoie.chat.data.Repo.dao.insert(ua.dvoie.chat.data.Msg("RT2", "a_b", false, "round", null,
                        System.currentTimeMillis() - 5_000, 1, localPath = f.path, mime = "video/mp4", width = 480, height = 480, durationMs = 6000, seen = true))
                }
            }.start()
        }
        if (intent.getBooleanExtra("failtest", false)) kotlinx.coroutines.runBlocking {
            // Ненадіслані («!»): текст і кружечок без файлу (повтор має сказати «надішліть заново»);
            // вхідне з номером і поштою (мають бути натискні); порожній чат — кнопка «Помахати»
            val dao = ua.dvoie.chat.data.Repo.dao
            val now = System.currentTimeMillis()
            dao.insert(ua.dvoie.chat.data.Msg("FT0", "a_b", false, "text", "Мій новий номер 067 123 45 67, пошта oksana.test@example.com",
                now - 30_000, 1, seen = true))
            dao.insert(ua.dvoie.chat.data.Msg("FT1", "a_b", true, "round", null, now - 20_000, -1,
                localPath = java.io.File(filesDir, "dbg/gone.mp4").path, mime = "video/mp4", width = 480, height = 480, durationMs = 4000))
            dao.insert(ua.dvoie.chat.data.Msg("FT2", "a_b", true, "text", "Інетік сьогодні кака", now - 10_000, -1))
            dao.upsertChat(ua.dvoie.chat.data.Chat("c_empty", "u_empty", "Марта", "marta", "https://picsum.photos/id/1011/300", "AAAA"))
        }
        if (intent.hasExtra("disguise")) ua.dvoie.chat.ui.Skins.setDisguise(intent.getBooleanExtra("disguise", false))
        setContent {
            DvoieTheme {
                // Екрани поза навігацією: --es screen call | signin | lock
                when (intent.getStringExtra("screen")) {
                    "call" -> {
                        val chat by androidx.compose.runtime.produceState<ua.dvoie.chat.data.Chat?>(null) { value = ua.dvoie.chat.data.Repo.dao.chat("a_b") }
                        ua.dvoie.chat.call.IncomingScreen(ua.dvoie.chat.call.CallManager.Incoming("a_b", "x", "peer", false, ""), chat, {}, {})
                        return@DvoieTheme
                    }
                    "setup" -> { ua.dvoie.chat.ui.SetupScreen(true) { }; return@DvoieTheme }
                    "callbar" -> {   // кнопки відеодзвінка: малий екран, великий шрифт
                        androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF1B1430))) {
                            ua.dvoie.chat.call.CallBar(false, true, true, true, false, androidx.compose.ui.Modifier.align(androidx.compose.ui.Alignment.BottomCenter), {}, {}, {}, {}, {})
                        }
                        return@DvoieTheme
                    }
                    "signin" -> { ua.dvoie.chat.ui.SignInScreen { }; return@DvoieTheme }
                    "lock" -> { ua.dvoie.chat.ui.LockScreen(); return@DvoieTheme }
                }
                if (intent.getBooleanExtra("real", false)) {
                    val nav = androidx.navigation.compose.rememberNavController()
                    val start = intent.getStringExtra("start")
                    LaunchedEffect(start) { if (start != null) { delay(300); nav.navigate(start) } }
                    androidx.navigation.compose.NavHost(nav, startDestination = "chats", enterTransition = { ua.dvoie.chat.ui.NavFx.enterOf(this) }, exitTransition = { ua.dvoie.chat.ui.NavFx.exit }, popEnterTransition = { ua.dvoie.chat.ui.NavFx.popEnter }, popExitTransition = { ua.dvoie.chat.ui.NavFx.popExit }) {
                        screen("chats") { ua.dvoie.chat.ui.ChatListScreen(nav) }
                        screen("settings") { ua.dvoie.chat.ui.SettingsScreen(nav) }
                        screen("notes") { ua.dvoie.chat.ui.NotesScreen(nav) }
                        screen("wishes") { ua.dvoie.chat.ui.WishesScreen(nav) }
                        screen("notes/{chat}") { ua.dvoie.chat.ui.NotesScreen(nav, it.arguments?.getString("chat")) }
                        screen("wishes/{chat}") { ua.dvoie.chat.ui.WishesScreen(nav, it.arguments?.getString("chat")) }
                        screen("search") { ua.dvoie.chat.ui.SearchScreen(nav) }
                        screen("chat/{id}") { ua.dvoie.chat.ui.ChatScreen(nav, it.arguments!!.getString("id")!!) }
                        screen("peer/{id}") { ua.dvoie.chat.ui.PeerScreen(nav, it.arguments!!.getString("id")!!) }
                        screen("newgroup") { ua.dvoie.chat.ui.NewGroupScreen(nav) }
                        screen("group/{id}") { ua.dvoie.chat.ui.GroupInfoScreen(nav, it.arguments!!.getString("id")!!) }
                        screen("settings/{sec}") { ua.dvoie.chat.ui.SettingsScreen(nav, it.arguments?.getString("sec")) }
                        screen("appearance") { ua.dvoie.chat.ui.AppearanceScreen(nav) }
                        screen("seal") { ua.dvoie.chat.ui.SealScreen(nav) }
                        screen("security") { ua.dvoie.chat.ui.SecurityScreen(nav) }
                        screen("unheard") { ua.dvoie.chat.ui.UnheardScreen(nav, null) }
                        screen("unheard/{chat}") { ua.dvoie.chat.ui.UnheardScreen(nav, it.arguments?.getString("chat")) }
                        screen("view/{id}") { ua.dvoie.chat.ui.MediaViewer(nav, it.arguments!!.getString("id")!!) }
                        screen("map/{id}") { ua.dvoie.chat.geo.MapScreen(nav, it.arguments!!.getString("id")!!) }
                    }
                    val gen by ua.dvoie.chat.data.Repo.dbGen.collectAsState()
                    LaunchedEffect(gen) { if (gen > 0) runCatching { nav.navigate("chats") { popUpTo(0) } } }
                    if (ua.dvoie.chat.ui.AppLock.locked.value) ua.dvoie.chat.ui.LockScreen()
                    else Box(Modifier.fillMaxSize()) { with(ua.dvoie.chat.ui.SavedHint) { Overlay() } }
                    return@DvoieTheme
                }
                val drawer = rememberDrawerState(DrawerValue.Closed)
                LaunchedEffect(Unit) { delay(1500); drawer.open() }
                ModalNavigationDrawer(
                    drawerState = drawer,
                    scrimColor = Color(0x66000000),
                    drawerContent = { AppDrawer { } },
                ) {
                    Box(Modifier.fillMaxSize().background(LocalChat.current.list), contentAlignment = Alignment.Center) {
                        Text("Список чатів")
                    }
                }
            }
        }
    }
}

/** Згенерувати тестове відео апаратним кодувальником (без камери). */
private fun makeTestVideo(f: java.io.File) {
    val w = 480; val h = 480
    val fmt = android.media.MediaFormat.createVideoFormat("video/avc", w, h).apply {
        setInteger(android.media.MediaFormat.KEY_COLOR_FORMAT, android.media.MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
        setInteger(android.media.MediaFormat.KEY_BIT_RATE, 1_000_000)
        setInteger(android.media.MediaFormat.KEY_FRAME_RATE, 30)
        setInteger(android.media.MediaFormat.KEY_I_FRAME_INTERVAL, 1)
    }
    val enc = android.media.MediaCodec.createEncoderByType("video/avc")
    enc.configure(fmt, null, null, android.media.MediaCodec.CONFIGURE_FLAG_ENCODE)
    val surf = enc.createInputSurface(); enc.start()
    val mux = android.media.MediaMuxer(f.path, android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    var track = -1; var started = false
    val info = android.media.MediaCodec.BufferInfo()
    fun drain(end: Boolean) {
        if (end) enc.signalEndOfInputStream()
        while (true) {
            val i = enc.dequeueOutputBuffer(info, 10_000)
            if (i == android.media.MediaCodec.INFO_TRY_AGAIN_LATER) { if (!end) return else continue }
            if (i == android.media.MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { track = mux.addTrack(enc.outputFormat); mux.start(); started = true; continue }
            if (i < 0) continue
            val buf = enc.getOutputBuffer(i)!!
            if (info.flags and android.media.MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
            if (info.size > 0 && started) mux.writeSampleData(track, buf, info)
            enc.releaseOutputBuffer(i, false)
            if (info.flags and android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
        }
    }
    val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    for (n in 0 until 180) {
        val cv = surf.lockHardwareCanvas()
        cv.drawColor(android.graphics.Color.HSVToColor(floatArrayOf((n * 2f) % 360, 0.5f, 0.45f)))
        p.color = android.graphics.Color.WHITE
        cv.drawCircle(240f + 140f * kotlin.math.cos(n / 15.0).toFloat(), 240f + 140f * kotlin.math.sin(n / 15.0).toFloat(), 50f, p)
        p.textSize = 90f; p.textAlign = android.graphics.Paint.Align.CENTER
        cv.drawText("${n / 30 + 1}", 240f, 270f, p)
        surf.unlockCanvasAndPost(cv)
        drain(false)
        Thread.sleep(33)
    }
    drain(true)
    enc.stop(); enc.release(); mux.stop(); mux.release(); surf.release()
}
