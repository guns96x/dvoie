package ua.dvoie.chat.ui

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import ua.dvoie.chat.L
import ua.dvoie.chat.MainActivity
import ua.dvoie.chat.R
import ua.dvoie.chat.data.Metrics
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.push.Notifier
import java.io.File
import kotlin.math.max
import kotlin.math.min

/**
 * «Вікно» — віджет на головний екран (24.12.2026): останнє фото від близької людини, її ім'я, скільки непрочитаного, і сердечко, яке надсилає «дотик»,
 * не відкриваючи застосунку. Надіслали одне одному фото — і воно вже на екрані.
 *
 * Показує рівно те, що людина дозволила сповіщенням ([Prefs.notifLevel]): 0 — фото й ім'я, 1 — обличчя й ім'я, 2 — нічого про те, хто це.
 * Під кодом під примусом, після виходу чи стирання — порожнє ([scene]); ховаємо першим ділом ([cover]), ще до зміни бази.
 */
object Window {
    private const val W = "window"
    internal const val HEART = "ua.dvoie.chat.HEART"
    private fun sp(ctx: Context) = ctx.getSharedPreferences(W, Context.MODE_PRIVATE)
    private fun ids(ctx: Context): IntArray = runCatching { AppWidgetManager.getInstance(ctx).getAppWidgetIds(ComponentName(ctx, WindowWidget::class.java)) }.getOrDefault(IntArray(0))

    /** Що саме намалювати. [photo] — файл; немає — обличчя ([chatId]); [hint] — ще не вибрали, кого показувати. */
    internal data class Scene(val name: String, val sub: String = "", val photo: String? = null, val chatId: String? = null, val unread: Int = 0, val face: Boolean = false, val heart: Boolean = false, val hint: Boolean = false)

    internal suspend fun scene(chat: String?): Scene {
        val blank = Scene("Dvoie")
        if (Repo.inDecoy || Repo.uid == null && !testing) return blank
        if (chat == null) return Scene(L("Вікно"), L("Торкніться й виберіть людину"), hint = true)
        val ch = Repo.dao.chat(chat) ?: return blank
        val n = Repo.dao.unseenCount(chat); val level = Prefs.notifLevel()
        if (level > 1) return blank.copy(sub = if (n > 0) L("Є нове повідомлення") else "", unread = n)
        // у чаті заборонено знімки екрана — фото звідти не місце на головному екрані: лишається обличчя
        val m = if (level == 0 && !ChatSafety.isSecure(chat)) Repo.dao.lastPhoto(chat)?.takeIf { File(it.localPath!!).exists() } else null
        val said = m?.text?.ifEmpty { null }?.let { RichText.plain(it, true).replace('\n', ' ') }
        return Scene(ch.peerName, listOfNotNull(said, m?.let { listTime(it.ts) }).joinToString(" · "), m?.localPath, chat, n, face = m == null, heart = !ch.isGroup)
    }
    /** Лише для перевірок: без входу в акаунт. */
    @Volatile internal var testing = false

    private var job: Job? = null
    /** Стежити за чатами, які показуємо. Віджетів немає — нічого не робимо. */
    fun watch(ctx: Context) {
        val app = ctx.applicationContext; job?.cancel()
        job = Repo.scope.launch { if (ids(app).isEmpty()) return@launch
            val chats = ids(app).toList().mapNotNull { sp(app).getString("c$it", null) }.distinct()
            Repo.dbGen.collectLatest {
            if (chats.isEmpty()) draw(app) else Repo.dao.windowTick(chats).distinctUntilChanged().conflate().collect { draw(app); delay(800) }
        } }
    }
    /** Екран застосунку сховали: могли змінити ім'я, замок чи «Вміст сповіщень». */
    fun refresh() { val app = Repo.app; if (ids(app).isNotEmpty()) Repo.scope.launch { draw(app) } }

    suspend fun draw(ctx: Context, only: IntArray = ids(ctx)) {
        for (id in only) runCatching { put(ctx, id, scene(sp(ctx).getString("c$id", null))) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; Repo.logError("window", it) }
    }

    /** Негайно прибрати обличчя й фото з головного екрана: код під примусом, стирання, вихід. Без бази й без черги. */
    fun cover(ctx: Context) { for (id in ids(ctx)) runCatching { val v = RemoteViews(ctx.packageName, R.layout.window); fill(ctx, v, id, Scene("Dvoie"), null); AppWidgetManager.getInstance(ctx).updateAppWidget(id, v) } }

    private suspend fun put(ctx: Context, id: Int, s: Scene, said: String? = null) {
        val m = AppWidgetManager.getInstance(ctx); val o = m.getAppWidgetOptions(id); val d = ctx.resources.displayMetrics.density
        // книжкова орієнтація: найменша ширина й найбільша висота; без відомостей (щойно додали) — квадрат
        val w = (o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).takeIf { it > 0 } ?: 160) * d; val h = (o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).takeIf { it > 0 } ?: 160) * d
        val k = min(1f, 720f / max(w, h))
        val face = if (s.face) s.chatId?.let { Repo.dao.chat(it) }?.let { runCatching { Notifier.avatar(ctx, it) }.getOrNull() } else null
        val pic = picture(s.photo, face, (w * k).toInt().coerceAtLeast(80), (h * k).toInt().coerceAtLeast(80), 26 * d * k)
        val v = RemoteViews(ctx.packageName, R.layout.window); fill(ctx, v, id, if (said == null) s else s.copy(sub = said), pic); m.updateAppWidget(id, v)
    }

    private fun fill(ctx: Context, v: RemoteViews, id: Int, s: Scene, pic: Bitmap?) {
        v.setImageViewBitmap(R.id.window_photo, pic); v.setInt(R.id.window_root, "setBackgroundResource", if (pic == null) R.drawable.window_bg else 0)   // під фото свого тла не треба: визирало б у кутках
        v.setTextViewText(R.id.window_name, s.name)
        v.setTextViewText(R.id.window_sub, s.sub); v.setViewVisibility(R.id.window_sub, if (s.sub.isEmpty()) View.GONE else View.VISIBLE)
        v.setTextViewText(R.id.window_count, if (s.unread > 99) "99+" else "${s.unread}"); v.setViewVisibility(R.id.window_count, if (s.unread > 0) View.VISIBLE else View.GONE)
        v.setContentDescription(R.id.window_count, L("Непрочитаних: {0}", s.unread))
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val open = if (s.hint) Intent(ctx, WindowSetupActivity::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            else Intent(ctx, MainActivity::class.java).apply { s.chatId?.let { putExtra("chatId", it) } }
        v.setOnClickPendingIntent(R.id.window_root, PendingIntent.getActivity(ctx, id * 2, open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), flags))
        v.setViewVisibility(R.id.window_heart, if (s.heart) View.VISIBLE else View.GONE); v.setContentDescription(R.id.window_heart, L("Надіслати дотик"))
        if (s.heart) v.setOnClickPendingIntent(R.id.window_heart, PendingIntent.getBroadcast(ctx, id * 2 + 1, Intent(ctx, WindowWidget::class.java).setAction(HEART).putExtra("id", id), flags))
    }

    /** Картинка на весь віджет: фото (чи обличчя на кольоровому тлі), знизу темніше — під ім'я, кутки заокруглені тут, бо до Android 12 система цього не робить. */
    internal fun picture(photo: String?, face: Bitmap?, w: Int, h: Int, r: Float): Bitmap? {
        val src = photo?.let { p ->
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(p, o)
            var n = 1; while (o.outWidth / (n * 2) >= w && o.outHeight / (n * 2) >= h) n *= 2
            BitmapFactory.decodeFile(p, BitmapFactory.Options().apply { inSampleSize = n })
        }
        if (src == null && face == null) return null
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(out); val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        fun round() = c.drawRoundRect(0f, 0f, w.toFloat(), h.toFloat(), r, r, p)
        if (src != null) {
            val s = max(w / src.width.toFloat(), h / src.height.toFloat())
            // обличчя частіше вище за середину: високе фото зсуваємо догори, а не ріжемо порівну
            p.shader = BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(Matrix().apply { setScale(s, s); postTranslate((w - src.width * s) / 2, (h - src.height * s) * 0.38f) }) }
            round()
        } else {
            p.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), 0xFF6F58E8.toInt(), 0xFFC45A9E.toInt(), Shader.TileMode.CLAMP); round(); p.shader = null
            val d = min(w, h) * 0.5f; val x = (w - d) / 2; val y = h * 0.42f - d / 2; c.drawBitmap(face!!, null, android.graphics.RectF(x, y, x + d, y + d), p)
        }
        p.shader = LinearGradient(0f, h * 0.5f, 0f, h.toFloat(), 0, 0xB3000000.toInt(), Shader.TileMode.CLAMP); round()
        return out
    }

    fun set(ctx: Context, id: Int, chat: String) { sp(ctx).edit().putString("c$id", chat).remove("next").apply(); Metrics.count("window_set"); watch(ctx) }
    fun forget(ctx: Context, gone: IntArray) { sp(ctx).edit().apply { gone.forEach { remove("c$it") } }.apply(); watch(ctx) }

    /** Додати з профілю людини: система сама спитає й поставить. false — цей головний екран так не вміє. */
    fun pin(ctx: Context, chat: String): Boolean {
        val m = AppWidgetManager.getInstance(ctx); if (!m.isRequestPinAppWidgetSupported) return false
        sp(ctx).edit().putString("next", chat).putLong("nextAt", System.currentTimeMillis()).commit()
        return m.requestPinAppWidget(ComponentName(ctx, WindowWidget::class.java), null, null)
    }
    /** Щойно поставлене з профілю: людину вже вибрано. */
    internal fun adopt(ctx: Context, ids: IntArray) {
        val next = sp(ctx).getString("next", null)?.takeIf { System.currentTimeMillis() - sp(ctx).getLong("nextAt", 0L) < 10 * 60_000L } ?: return
        ids.firstOrNull { sp(ctx).getString("c$it", null) == null }?.let { set(ctx, it, next) }
    }

    private var heartAt = 0L
    /** Сердечко: «тук-тук» по вібрації в близької людини. Не частіше ніж раз на 3 с. */
    internal suspend fun heart(ctx: Context, id: Int) {
        val chat = sp(ctx).getString("c$id", null) ?: return; val s = scene(chat); if (!s.heart || System.currentTimeMillis() - heartAt < 3_000) return
        heartAt = System.currentTimeMillis(); Haptic.quick(ctx, soft = true); Metrics.count("window_heart")
        try {
            // «Надіслано» — лише коли справді пішло; довше за мить — так і кажемо, що ще йде
            val sent = if (ua.dvoie.chat.data.Net.online.value) Repo.sendBuzz(chat, listOf(0L, 180L, 620L, 180L)) else null
            val ok = sent != null && (kotlinx.coroutines.withTimeoutOrNull(350) { sent.await() }
                ?: run { put(ctx, id, s, L("Надсилаю…")); kotlinx.coroutines.withTimeoutOrNull(4_650) { sent.await() } }) == true
            put(ctx, id, s, if (ok) L("Дотик надіслано") else L("Немає зв'язку")); delay(1_800)
        } finally { kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { draw(ctx, intArrayOf(id)) } }   // напис не має лишитись там назавжди
    }
}

/** Закритий для інших застосунків: оновлення шле система, сердечко — ми самі. */
class WindowWidget : AppWidgetProvider() {
    private fun later(work: suspend () -> Unit) { val r = goAsync(); Repo.scope.launch { try { kotlinx.coroutines.withTimeoutOrNull(9_000) { work() } } finally { r.finish() } } }
    override fun onReceive(ctx: Context, i: Intent) { if (i.action == Window.HEART) later { Window.heart(ctx, i.getIntExtra("id", 0)) } else super.onReceive(ctx, i) }
    override fun onUpdate(ctx: Context, m: AppWidgetManager, ids: IntArray) { Window.adopt(ctx, ids); Window.watch(ctx); later { Window.draw(ctx, ids) } }
    override fun onAppWidgetOptionsChanged(ctx: Context, m: AppWidgetManager, id: Int, o: Bundle) = later { Window.draw(ctx, intArrayOf(id)) }
    override fun onDeleted(ctx: Context, ids: IntArray) = Window.forget(ctx, ids)
}

/** «Кого показувати?» — одразу після додавання або з меню віджета. Під замком — спершу код. */
class WindowSetupActivity : ComponentActivity() {
    override fun attachBaseContext(base: android.content.Context) { super.attachBaseContext(base); calmFont(base) }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID); val back = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        setResult(RESULT_CANCELED, back); if (id == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }
        AppLock.applyWindow(this)
        setContent { DvoieTheme { Box(Modifier.fillMaxSize()) {
            if (AppLock.covered) LockScreen()
            else ChatsDialog(L("Кого показувати у «Вікні»?"), "", many = false, head = { Text(L("Останнє фото з чату бачитиме кожен, хто бачить ваш екран. Щоб ні — виберіть менше в «Вміст сповіщень»."), color = LocalChat.current.secondary, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(bottom = 10.dp)) },
                onDismiss = { finish() }) { Window.set(applicationContext, id, it[0]); setResult(RESULT_OK, back); finish() }
        } } }
    }
}

/** «На головний екран» із профілю людини. */
fun pinWindow(ctx: Context, chat: String) {
    if (!Window.pin(ctx, chat)) Toast.makeText(ctx, L("Потримайте палець на головному екрані → «Віджети» → Dvoie"), Toast.LENGTH_LONG).show()
}
