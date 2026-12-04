package ua.dvoie.chat.ui

import ua.dvoie.chat.L

import android.content.Context
import androidx.compose.runtime.mutableStateMapOf

/**
 * Безпека окремого чату (синхронізується з співрозмовником керуючим повідомленням):
 *  • автовидалення — повідомлення зникають в обох через заданий час після надсилання;
 *  • заборона скріншотів — у цьому чаті екран не зняти ні вам, ні співрозмовнику;
 *  • заборона ШІ — людина забороняє обробляти СВОЇ повідомлення через ШІ (Gemini) на телефоні співрозмовника.
 *    Діє чесно на клієнтах Dvoie: у захищеному чаті ШІ вимкнено для обох, а «noai» вимикає ШІ лише для її повідомлень.
 */
object ChatSafety {
    private lateinit var sp: android.content.SharedPreferences
    /** chatId → через скільки мс після надсилання зникають повідомлення (0 — вимкнено). */
    val ttl = mutableStateMapOf<String, Long>()
    val secure = mutableStateMapOf<String, Boolean>()
    /** Я заборонив співрозмовнику ШІ для моїх повідомлень. */
    val noAiMine = mutableStateMapOf<String, Boolean>()
    /** Співрозмовник заборонив мені ШІ для його повідомлень. */
    val noAiPeer = mutableStateMapOf<String, Boolean>()

    val ttlOptions = listOf(
        0L to L("Вимкнено"),
        30 * 60_000L to L("30 хвилин"),
        3_600_000L to L("1 година"),
        86_400_000L to L("1 доба"),
        7 * 86_400_000L to L("1 тиждень"),
    )

    fun label(ms: Long) = ttlOptions.firstOrNull { it.first == ms }?.second ?: L("{0} хв", ms / 60_000)
    fun short(ms: Long) = when {
        ms >= 7 * 86_400_000L -> L("{0} тиж", ms / (7 * 86_400_000L))
        ms >= 86_400_000L -> L("{0} д", ms / 86_400_000L)
        ms >= 3_600_000L -> L("{0} год", ms / 3_600_000L)
        else -> L("{0} хв", ms / 60_000)
    }

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("safety", Context.MODE_PRIVATE)
        sp.all.forEach { (k, v) ->
            when {
                k.startsWith("ttl_") && v is Long && v > 0 -> ttl[k.removePrefix("ttl_")] = v
                k.startsWith("sec_") && v == true -> secure[k.removePrefix("sec_")] = true
                k.startsWith("noaim_") && v == true -> noAiMine[k.removePrefix("noaim_")] = true
                k.startsWith("noaip_") && v == true -> noAiPeer[k.removePrefix("noaip_")] = true
            }
        }
    }

    fun ttlOf(chatId: String) = ttl[chatId] ?: 0L
    fun isSecure(chatId: String) = secure[chatId] == true

    fun applyTtl(chatId: String, ms: Long) {
        if (ms > 0) ttl[chatId] = ms else ttl.remove(chatId)
        sp.edit().putLong("ttl_$chatId", ms).apply()
    }

    fun applyNoAiMine(chatId: String, on: Boolean) {
        if (on) noAiMine[chatId] = true else noAiMine.remove(chatId)
        sp.edit().putBoolean("noaim_$chatId", on).apply()
    }

    fun applyNoAiPeer(chatId: String, on: Boolean) {
        if (on) noAiPeer[chatId] = true else noAiPeer.remove(chatId)
        sp.edit().putBoolean("noaip_$chatId", on).apply()
    }

    /** Чому ШІ не можна для цього (null — можна). [fromPeer] — дія стосується повідомлень співрозмовника. */
    fun aiBlocked(chatId: String, fromPeer: Boolean): String? = when {
        isSecure(chatId) -> L("У захищеному чаті (без скріншотів) ШІ вимкнено")
        fromPeer && noAiPeer[chatId] == true -> L("Співрозмовник заборонив обробляти свої повідомлення через ШІ")
        else -> null
    }

    fun applySecure(chatId: String, on: Boolean) {
        if (on) secure[chatId] = true else secure.remove(chatId)
        sp.edit().putBoolean("sec_$chatId", on).apply()
    }
}
