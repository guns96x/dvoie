package ua.dvoie.chat.data

import kotlin.math.abs

/**
 * Альбоми: кілька фото й відео, надісланих поспіль однією людиною, у стрічці показуються однією сіткою.
 * Це лише показ — кожне фото лишається окремим повідомленням (формат на сервері й база не змінились), тож старі
 * версії застосунку бачать їх, як раніше, а давні фото в новій версії групуються самі.
 */
object Albums {
    const val MAX = 10
    /** Більша пауза між сусідніми фото — це вже окремі повідомлення. */
    const val GAP = 60_000L

    /** Розшифровка, печатка, одноразове, капсула — таке показуємо окремою бульбашкою. */
    private fun fits(m: Msg) = (m.type == "image" || m.type == "video") && !m.deleted && !m.once && m.openAt == 0L &&
        m.transcript == null && m.sealMine == null && m.sealPeer == null

    /** Підпис закінчує альбом: він під останнім фото і стосується всіх перед ним; наступне фото — уже про інше. */
    private fun joins(older: Msg, newer: Msg) = older.text.isNullOrEmpty() && fits(older) && fits(newer) && older.fromMe == newer.fromMe &&
        older.sender == newer.sender && older.replyTo == newer.replyTo && older.fwd == newer.fwd &&
        (older.sendAt == 0L) == (newer.sendAt == 0L) && (older.sendAt == newer.sendAt) &&
        abs(newer.ts - older.ts) <= GAP && ua.dvoie.chat.ui.sameDay(older.ts, newer.ts)

    /** [old] — від найдавнішого. [breakAt] — перше непрочитане: перед ним стоїть риска, тож альбом там розривається. */
    fun group(old: List<Msg>, breakAt: String? = null): List<List<Msg>> {
        val out = ArrayList<MutableList<Msg>>(old.size)
        old.forEach { m ->
            val run = out.lastOrNull()
            if (run != null && run.size < MAX && m.id != breakAt && joins(run.last(), m)) run.add(m) else out.add(mutableListOf(m))
        }
        return out
    }

    /**
     * Стрічка чату: [items] — від найновішого, по одному на рядок; альбом представляє його найдавніше фото
     * (тоді ключ рядка не змінюється, коли надходить наступне). Індекси прокрутки — саме за [items], через [indexOf].
     */
    class Feed(msgs: List<Msg>, breakAt: String? = null) {
        val items: List<Msg>
        private val albums = HashMap<String, List<Msg>>()
        private val lead = HashMap<String, String>()

        init {
            items = group(msgs.asReversed(), breakAt).map { g ->
                val first = g.first()
                if (g.size > 1) { albums[first.id] = g; g.forEach { lead[it.id] = first.id } }
                first
            }.asReversed()
        }

        /** Фото альбому від найдавнішого; null — звичайне повідомлення. */
        fun album(m: Msg): List<Msg>? = albums[m.id]
        /** Альбом, у якому лежить це фото (будь-яке, не лише перше). */
        fun albumOf(id: String): List<Msg>? = albums[rowId(id)]
        fun rowId(id: String): String = lead[id] ?: id
        fun indexOf(id: String): Int { val r = rowId(id); return items.indexOfFirst { it.id == r } }
        fun members(from: Int, to: Int): List<Msg> = items.subList(from, to).flatMap { albums[it.id] ?: listOf(it) }
    }

    /** Рядок сітки: номери фото й висота відносно ширини альбому. */
    class Line(val idx: List<Int>, val height: Float)

    private val SPLIT = mapOf(
        2 to listOf(2), 3 to listOf(1, 2), 4 to listOf(2, 2), 5 to listOf(2, 3), 6 to listOf(3, 3),
        7 to listOf(2, 2, 3), 8 to listOf(2, 3, 3), 9 to listOf(3, 3, 3), 10 to listOf(2, 2, 3, 3),
    )

    fun ratio(m: Msg) = if (m.width > 0 && m.height > 0) (m.width.toFloat() / m.height).coerceIn(0.6f, 1.8f) else 1f

    /** Розкладка: у рядку ширина ділиться за пропорціями фото, висота — така, щоб майже нічого не обрізати. */
    fun layout(ratios: List<Float>): List<Line> {
        val n = ratios.size
        val split = when {
            n == 2 && ratios.all { it > 1.2f } -> listOf(1, 1)
            else -> SPLIT[n] ?: ratios.chunked(3).map { it.size }
        }
        var at = 0
        return split.map { k ->
            val idx = (at until at + k).toList()
            at += k
            Line(idx, (1f / idx.map { ratios[it] }.sum()).coerceIn(if (k == 1) 0.5f else 0.3f, if (k == 1) 0.75f else 0.7f))
        }
    }
}
