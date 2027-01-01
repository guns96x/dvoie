package ua.dvoie.chat.ui

import android.content.Context
import android.content.Intent

/**
 * Прохання зі сповіщень: подзвонити, приєднатися до рації, увімкнути голосове, «потрібна допомога».
 * Головне вікно відкрите для всього телефона (значок, «Поділитися», запрошення), тож будь-яка програма могла б попросити подзвонити від імені людини
 * (рев'ю Astra, 31.12.2026). Тому виконуємо лише прохання з позначкою, яку знаємо тільки ми: вона лежить у власних налаштуваннях і їде всередині
 * нашого ж PendingIntent, звідки її не прочитати.
 */
internal object Wishes {
    private fun mark(ctx: Context): String = synchronized(this) {
        val sp = ctx.applicationContext.getSharedPreferences("door", Context.MODE_PRIVATE)
        sp.getString("own", null) ?: java.util.UUID.randomUUID().toString().also { sp.edit().putString("own", it).commit() }
    }
    /** Підписати свій інтент: без цього прохання не виконається. */
    fun own(ctx: Context, i: Intent): Intent = i.putExtra("own", mark(ctx))
    fun isOwn(ctx: Context, i: Intent) = i.getStringExtra("own") == mark(ctx)

    /** Натиснули щось інше або базу перемкнули кодом: попереднє прохання вже не чинне. */
    fun forget() {
        CallSoon.wanted = null; CallSoon.sos = null; ua.dvoie.chat.call.Radio.joinAsked = null
        ua.dvoie.chat.media.ListenQueue.wish = null; ua.dvoie.chat.media.PlaySoon.drop(); ChatJump.done()
    }
}
