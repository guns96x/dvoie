package ua.dvoie.chat.data

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import ua.dvoie.chat.crypto.Crypto
import java.io.File

/**
 * Великий файл уже наполовину в хмарі, а нас зупинили: Android дає фоновій задачі 10 хвилин, процес можуть убити, мережа — зникнути надовго.
 * Раніше щоразу починали з нуля, тож довге відео з телефона в кишені на слабкому інтернеті не доходило ніколи (24.12.2026).
 * Тепер пам'ятаємо почате — той самий зашифрований файл, його ключ, адресу й сеанс передачі — і продовжуємо з місця обриву.
 */
internal object Halves {
    class Half(val path: String, val key: ByteArray, val hash: String, val enc: File, val session: Uri)

    /** Менше — простіше наново. */
    const val WORTH = 4_000_000L
    /** Сеанс у Google живе тиждень, але недописане в кеші прибираємо за три дні (DvoieApp.tidyCache). */
    private const val LIVES = 3 * 86_400_000L
    private fun sp(ctx: Context) = ctx.getSharedPreferences("halves", Context.MODE_PRIVATE)

    /** [src] — файл, з якого зроблено зашифрований: відео могли стиснути наново, і тоді почате вже не про нього. */
    fun keep(ctx: Context, id: String, h: Half, src: File) {
        val j = JSONObject().put("p", h.path).put("k", Crypto.b64e(h.key)).put("h", h.hash).put("f", h.enc.name).put("n", h.enc.length()).put("s", h.session.toString())
            .put("src", src.name).put("len", src.length()).put("t", System.currentTimeMillis())
        sp(ctx).edit().putString(id, Crypto.ksSeal(j.toString().toByteArray())).apply()
    }

    fun get(ctx: Context, id: String, src: File): Half? {
        val s = sp(ctx).getString(id, null) ?: return null
        val h = runCatching {
            val j = JSONObject(String(Crypto.ksOpen(s))); val f = File(ctx.cacheDir, j.getString("f"))
            if (System.currentTimeMillis() - j.getLong("t") > LIVES || f.length() != j.getLong("n") || src.name != j.getString("src") || src.length() != j.getLong("len")) null
            else Half(j.getString("p"), Crypto.b64d(j.getString("k")), j.getString("h"), f, Uri.parse(j.getString("s")))
        }.getOrNull()
        if (h == null) drop(ctx, id)
        return h
    }

    fun ids(ctx: Context): List<String> = sp(ctx).all.keys.toList()
    /** Повідомлення видалили: зашифрована копія й ключ до неї теж мають зникнути, а не чекати прибирання три дні. */
    fun erase(ctx: Context, id: String) { drop(ctx, id); ctx.cacheDir.listFiles { f -> f.name.startsWith("$id.") && f.name.endsWith(".enc") }?.forEach { it.delete() } }

    fun drop(ctx: Context, id: String) { if (sp(ctx).contains(id)) sp(ctx).edit().remove(id).apply() }

    /** Записи, чиїх файлів уже немає (повідомлення видалили, кеш почистили). */
    fun tidy(ctx: Context) = sp(ctx).all.forEach { (id, v) ->
        val f = runCatching { JSONObject(String(Crypto.ksOpen(v as String))).getString("f") }.getOrNull()
        if (f == null || !File(ctx.cacheDir, f).exists()) drop(ctx, id)
    }
}
