package ua.dvoie.chat.data

/**
 * Системний журнал без вмісту: текст винятку може нести розшифроване (JSONException друкує сам рядок), а журнал бачать програми діагностики й кожен, хто під'єднає телефон.
 * Тому винятки — лише очищені ([Diag.scrub]), а подробиці — лише в debug. android.util.Log напряму не вживати: сторож `log-direct`.
 */
internal object Log {
    fun d(tag: String, m: String) { if (ua.dvoie.chat.BuildConfig.DEBUG) android.util.Log.d(tag, m) }
    fun i(tag: String, m: String) { android.util.Log.i(tag, m) }
    fun w(tag: String, m: String, e: Throwable? = null) { android.util.Log.w(tag, m + tail(e)) }
    fun e(tag: String, m: String, e: Throwable? = null) { android.util.Log.e(tag, m + tail(e)) }
    private fun tail(e: Throwable?) = if (e == null) "" else "\n" + Diag.scrub(e.stackTraceToString(), e is Tech)
}
