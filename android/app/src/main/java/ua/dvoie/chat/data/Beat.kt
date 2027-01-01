package ua.dvoie.chat.data

/**
 * Коли писати в профіль «я онлайн» (docs/COSTS.md, 28.12.2026).
 *
 * Раніше — щодві хвилини, поки Dvoie на екрані, навіть коли з близьких нікого немає й дивитись нікому; а кожен запис платний.
 * Тепер — лише поки хтось із них теж у застосунку. Щойно хтось відкрив Dvoie, його профіль змінюється, ми це чуємо
 * (listenPeer) і одразу пишемо своє — він бачить «онлайн» за мить. Старі версії бачать те саме: поля й строки ті самі.
 *
 * З Cloudflare ([Live]) — ще рідше: хто з'єднаний, бачить нас там. Пишемо лише для тих, хто туди не дістається, і раз на [QUIET]:
 * за профілем телефон у фоні впізнає мить для «надіслати, коли буде в мережі».
 *
 * Годинники в людей різні, тому «він тут» рахуємо від миті, коли його позначка змінилась у нас на очах, а не від її значення.
 */
internal class Beat(private val now: () -> Long) {
    private class Seen(val mark: Long, val at: Long)
    private val here = HashMap<String, Seen>()       // хто зараз у застосунку
    private val known = HashSet<String>()            // про кого взагалі вже чули
    private val lost = HashSet<String>()             // слухач обірвався: не знаємо, чи людина тут
    private var sent: Long? = null
    private var wrote: Long? = null                  // останній запис узагалі, хоч би скільки разів відкривали

    /** Живе з'єднання є: [on] — бачить нас там зараз, [can] — уміє туди дістатись, коли відкриє Dvoie. */
    class Hub(val on: (String) -> Boolean, val can: (String) -> Boolean)

    /** Профіль близької людини змінився чи щойно прочитаний. */
    @Synchronized fun heard(uid: String, online: Boolean, mark: Long) {
        known += uid; lost -= uid
        if (!online) here.remove(uid) else if (here[uid]?.mark != mark) here[uid] = Seen(mark, now())
    }

    /** Слухач цієї людини обірвався — поки не почуємо знову, вважаємо, що вона може дивитись. */
    @Synchronized fun lost(uid: String) { lost += uid }

    /** Слухачі вимкнено: що було, того вже не знаємо. */
    @Synchronized fun forget() { here.clear(); known.clear(); lost.clear() }

    /** Застосунок щойно відкрили — найближчий запис піде за будь-яких умов. */
    @Synchronized fun opened() { sent = null }

    /** Чи час писати; так — вважаємо, що написали. [loud] — нас мали б бачити через Cloudflare, а з'єднання немає: доки не скажемо тут, ті, хто там, і самі мовчатимуть.
     *  [watch] — за ким стежимо; null — не знаємо, хто дивиться (тоді як раніше). */
    @Synchronized fun due(watch: Set<String>?, hub: Hub? = null, loud: Boolean = false): Boolean {
        val t = now(); val last = sent
        fun fresh(u: String) = here[u]?.let { t - it.at < STAYS } == true
        val need = if (hub == null) null else watch?.filter { !hub.on(it) && (!hub.can(it) || it in lost || fresh(it)) }
        if (need != null && need.isEmpty()) { wrote?.let { if (t - it < QUIET) return false } }
        else {
            val seen = if (need != null) need.any { it in lost || it !in known || fresh(it) } else loud || watch == null || lost.isNotEmpty() || watch.any { it !in known } || here.values.any { t - it.at < STAYS }
            if (last != null && t - last < (if (seen) OFTEN else RARE)) return false
        }
        sent = t; wrote = t; return true
    }

    companion object {
        const val OFTEN = 120_000L      // «онлайн» свіжий 150 с (Repo.listenPeer, і в старих версіях)
        /** Нікого немає: зрідка — щоб «був(ла) о …» не брехало на пів дня, якщо систему чи застосунок уб'ють без попередження. */
        const val RARE = 15 * 60_000L
        /** Усі, хто може дивитись, бачать нас через Cloudflare. */
        const val QUIET = 30 * 60_000L
        /** Скільки вважати, що людина ще тут, без нової позначки: її застосунок міг упасти, не сказавши «пішла». */
        const val STAYS = 5 * 60_000L
    }
}
