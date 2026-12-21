package ua.dvoie.chat.data

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Анонімна статистика використання й швидкості — щоб бачити, що люди реально використовують і де повільно
 * (напр. скільки йде відео: підготовка/стиснення, шифрування й вивантаження, розміри до й після).
 * НІКОЛИ не містить вмісту повідомлень, імен, контактів чи місць — лише назви дій, кількість, тривалість і розміри.
 * Збирається, лише поки ввімкнено (Налаштування → Застосунок → «Анонімна статистика»; про це сказано в угоді).
 * Пишеться раз на кілька хвилин / при згортанні в users/{uid}/private/stats_<день> (лише власник; розробник — у консолі).
 */
object Metrics {
    val enabled = mutableStateOf(true)
    private val counts = ConcurrentHashMap<String, Long>()
    private val timings = java.util.Collections.synchronizedList(mutableListOf<Map<String, Any>>())
    private var sp: android.content.SharedPreferences? = null

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("metrics", Context.MODE_PRIVATE)
        enabled.value = sp?.getBoolean("on", true) ?: true
    }

    fun setEnabled(on: Boolean) {
        enabled.value = on; sp?.edit()?.putBoolean("on", on)?.apply()
        if (!on) { counts.clear(); timings.clear() }
    }

    /** Людина скористалась функцією. */
    fun count(name: String) { if (enabled.value) counts.merge(name, 1L, Long::plus) }

    /** Скільки тривав крок (мс) + технічні подробиці (розміри, тривалість відео). */
    fun timing(name: String, ms: Long, extra: Map<String, Any?> = emptyMap()) {
        if (!enabled.value) return
        val row = HashMap<String, Any>(); row["n"] = name; row["ms"] = ms; row["t"] = System.currentTimeMillis()
        extra.forEach { (k, v) -> if (v != null) row[k] = v }
        synchronized(timings) { timings += row; if (timings.size > 60) timings.removeAt(0) }
        count(name)
    }

    /** Відправити накопичене (при згортанні застосунку). */
    fun flush() {
        if (!enabled.value) return
        val me = Repo.uid ?: return
        val c = HashMap(counts); counts.clear()
        val t = synchronized(timings) { timings.toList().also { timings.clear() } }
        if (c.isEmpty() && t.isEmpty()) return
        val doc = HashMap<String, Any>()
        c.forEach { (k, v) -> doc["c_$k"] = FieldValue.increment(v) }
        if (t.isNotEmpty()) doc["timings"] = FieldValue.arrayUnion(*t.toTypedArray())
        doc["app"] = ua.dvoie.chat.BuildConfig.VERSION_NAME
        doc["device"] = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}"
        doc["sdk"] = android.os.Build.VERSION.SDK_INT
        doc["net"] = if (Net.online.value) "online" else "offline"
        val day = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
        runCatching {
            FirebaseFirestore.getInstance().collection("users").document(me).collection("private")
                .document("stats_$day").set(doc, SetOptions.merge())
        }
    }
}
