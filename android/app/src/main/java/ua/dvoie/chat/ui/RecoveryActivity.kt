package ua.dvoie.chat.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import ua.dvoie.chat.BuildConfig
import ua.dvoie.chat.L
import ua.dvoie.chat.MainActivity
import ua.dvoie.chat.data.Reports

/**
 * Застосунок тричі поспіль закрився під час запуску: замість нескінченного «відкрив — зник» — пояснення й вихід.
 * Навмисно без Compose, бази й стилів: екран має відкритись, навіть якщо зламано саме їх. Нічого з даних людини не видаляє.
 * Живе у своєму процесі (маніфест, «:recovery»): коли головний упаде ще раз, пояснення лишається на екрані.
 */
class RecoveryActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val d = resources.displayMetrics.density
        fun px(v: Int) = (v * d).toInt()
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL; setPadding(px(28), px(48), px(28), px(32)) }
        fun text(s: String, size: Float, color: Int, bold: Boolean = false, top: Int = 0) = box.addView(TextView(this).apply {
            text = s; textSize = size; setTextColor(color); setLineSpacing(0f, 1.18f); if (bold) typeface = Typeface.DEFAULT_BOLD; setPadding(0, px(top), 0, 0)
        })
        fun button(s: String, main: Boolean, top: Int, act: () -> Unit) = box.addView(TextView(this).apply {
            text = s; textSize = 16f; gravity = Gravity.CENTER; typeface = Typeface.DEFAULT_BOLD; isClickable = true; isFocusable = true; minHeight = px(52)
            setPadding(px(16), px(12), px(16), px(12)); setTextColor(if (main) Color.WHITE else 0xFFC9BEFF.toInt())
            background = GradientDrawable().apply { cornerRadius = 16 * d; setColor(if (main) 0xFF7C5CFF.toInt() else 0x1FFFFFFF) }
            setOnClickListener { act() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = px(top) })

        text(L("Dvoie не може запуститися"), 26f, Color.WHITE, bold = true)
        text(L("Застосунок кілька разів поспіль закрився під час запуску. Повідомлення, фото й ключі на місці: їх не зачеплено."), 16f, 0xFFD9D4F0.toInt(), top = 12)
        text(if (Reports.enabled.value) L("Технічний опис збою вже надсилається розробнику. Спробуйте запустити ще раз або очистити тимчасові файли.")
            else L("Звіти про збої вимкнено. Щоб збій виправили, напишіть розробнику."), 16f, 0xFFD9D4F0.toInt(), top = 10)
        button(L("Запустити ще раз"), true, 28) { again() }
        button(L("Очистити тимчасові файли й запустити"), false, 10) { stopMain(); runCatching { cacheDir.listFiles()?.forEach { it.deleteRecursively() } }; again() }
        button(L("Написати розробнику"), false, 10) { mail() }
        text(L("Не видаляйте застосунок: разом із ним зникне листування, якого немає в резервній копії."), 13f, 0xFFA79FD0.toInt(), top = 20)

        setContentView(ScrollView(this).apply { isFillViewport = true; setBackgroundColor(0xFF1C1836.toInt()); addView(box) })
        window.statusBarColor = 0xFF1C1836.toInt(); window.navigationBarColor = 0xFF1C1836.toInt()
    }

    /** Головний процес пам'ятає, що застосунок падає, — потрібен новий. */
    private fun stopMain() = runCatching {
        getSystemService(android.app.ActivityManager::class.java).runningAppProcesses.orEmpty().filter { it.processName == packageName }.forEach { android.os.Process.killProcess(it.pid) }
    }

    private fun again() {
        stopMain(); Reports.retryStart(); startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK)); finish()
        Runtime.getRuntime().exit(0)   // цей процес своє зробив
    }

    private fun mail() = writeToDeveloper(this, L("Dvoie не запускається"), Reports.lastFatal()?.let { "${it.msg}\n${it.stack.take(1500)}" }.orEmpty())
}

/** Лист розробнику, коли з самого застосунку написати не можна (не запускається чи не вдається ввійти). Людина бачить увесь текст до надсилання. */
internal fun writeToDeveloper(a: android.content.Context, subject: String, tech: String) {
    val body = L("Опишіть, будь ласка, що сталося:") + "\n\n\n—\nDvoie ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}), Android ${android.os.Build.VERSION.RELEASE}, ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}\n$tech"
    runCatching { a.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:guns96x@gmail.com")).putExtra(Intent.EXTRA_SUBJECT, subject).putExtra(Intent.EXTRA_TEXT, body)) }
        .onFailure { android.widget.Toast.makeText(a, L("Не знайдено поштового застосунку. Адреса: {0}", "guns96x@gmail.com"), android.widget.Toast.LENGTH_LONG).show() }
}
