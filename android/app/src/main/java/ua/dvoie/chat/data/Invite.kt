package ua.dvoie.chat.data

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import com.android.installreferrer.api.InstallReferrerClient
import com.android.installreferrer.api.InstallReferrerStateListener
import kotlinx.coroutines.launch

/**
 * Запрошення посиланням чи QR-кодом: https://…/u/нік. Є Dvoie — він питає «Почати чат?»; немає — сторінка (hosting/u.html) веде в Google Play, і після
 * встановлення нікнейм приходить звідти ж ([fromStore]). Раніше нікнейм диктували, а людина шукала, де його набрати без помилки.
 *
 * Чат сам не відкривається: посилання може надіслати будь-хто, тож питаємо, показавши, хто це.
 */
object Invite {
    fun link(nick: String) = "${ua.dvoie.chat.ui.SITE}/u/$nick"

    private const val NICK = "([A-Za-z0-9_]{3,24})"
    private val address = Regex("(?i)^(?:https://dvoie-chat-1611\\.(?:web\\.app|firebaseapp\\.com)/u/|dvoie://u/)@?$NICK/?(?:[?#].*)?$")
    /** Нікнейм з адреси; null — адреса не наша чи зіпсована. */
    fun nickOf(url: String?): String? = url?.takeIf { it.length < 300 }?.let { address.find(it) }?.groupValues?.get(1)
    /** Нікнейм із того, що передав Google Play: «u=нік», інколи разом із «utm_source=…». */
    fun nickOfStore(s: String?): String? = s?.takeIf { it.length < 500 }?.split('&')?.firstNotNullOfOrNull { Regex("^u=$NICK$").find(it)?.groupValues?.get(1) }

    /** Чиє запрошення чекає відповіді (діалог — ui/InviteUi.kt). Пам'ятаємо й на диску: між посиланням і чатом бувають вхід, профіль і перезапуск. */
    val asked = mutableStateOf<String?>(null)
    private fun sp(ctx: Context) = ctx.getSharedPreferences("invite", Context.MODE_PRIVATE)

    fun keep(ctx: Context, nick: String) { sp(ctx).edit().putString("nick", nick).apply(); asked.value = nick; Metrics.count("invite_open") }
    /** Без зв'язку: сховали, але не забули — покажемо наступного запуску. */
    fun later() { asked.value = null }
    fun done(ctx: Context) { sp(ctx).edit().remove("nick").apply(); asked.value = null }

    fun init(ctx: Context) {
        asked.value = sp(ctx).getString("nick", null)
        if (!sp(ctx).getBoolean("store", false)) Repo.scope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { fromStore(ctx) } }
    }

    /** Один раз після встановлення: з якого запрошення людина прийшла в Google Play. Немає Play чи відповіді — просто без цього. */
    private fun fromStore(ctx: Context) {
        val cl = InstallReferrerClient.newBuilder(ctx).build()
        cl.startConnection(object : InstallReferrerStateListener {
            override fun onInstallReferrerSetupFinished(code: Int) {
                runCatching {
                    if (code == InstallReferrerClient.InstallReferrerResponse.SERVICE_UNAVAILABLE) return@runCatching   // Play ще прокидається — наступного запуску
                    sp(ctx).edit().putBoolean("store", true).apply()
                    if (code != InstallReferrerClient.InstallReferrerResponse.OK) return@runCatching
                    nickOfStore(cl.installReferrer.installReferrer)?.let { if (asked.value == null) keep(ctx, it); Metrics.first("from_invite") }
                }.onFailure { Repo.logError("referrer", it) }
                runCatching { cl.endConnection() }
            }
            override fun onInstallReferrerServiceDisconnected() {}
        })
    }
}
