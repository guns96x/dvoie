package ua.dvoie.chat.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** Запис зроблено, а відповідь загубилась: Firestore шле його вдруге, правила повтор відхиляють (стенд, частина «обрив», 31.12.2026). Сам [butDone] — на телефоні: `RepeatTest`. */
class AgainTest {
    /**
     * Правила, за якими повтор того самого запису — відмова: удруге не створити («update: if false») або не видалити (правило дивиться в документ, якого вже немає).
     * З'явилось нове — у коді має стояти [butDone] (чи інша перевірка «а може, вже зроблено»), тоді допишіть сюди.
     */
    @Test fun everyRuleThatRefusesRepeatIsKnown() {
        val f = listOf("../../firestore.rules", "../firestore.rules", "firestore.rules").map(::File).first { it.exists() }
        var at = ""; val found = sortedSetOf<String>()
        val inGroup = { n: Int -> n in f.readLines().let { L -> L.indexOfFirst { "match /groups/{gid}" in it }..L.indexOfFirst { "match /chats/{chatId}" in it } } }
        f.readLines().forEachIndexed { n, l ->
            Regex("""match /(\w+)/\{""").find(l)?.let { at = (if (inGroup(n) && it.groupValues[1] != "groups") "groups/" else "") + it.groupValues[1] }
            if (Regex("""allow update: if false""").containsMatchIn(l)) found += "$at: створити"
            if (Regex("""allow [\w, ]*delete""").containsMatchIn(l) && Regex("""resource\.data|\bo\(\)""").containsMatchIn(l) && "resource == null" !in l) found += "$at: видалити"
        }
        assertEquals(sortedSetOf(
            "usernames: створити",        // Repo.claim
            "usernames: видалити",        // старий нікнейм: помилку й так ніхто не бачить (runCatching)
            "emails: видалити",           // відбиток пошти: так само
            "groups: видалити",           // Groups.deleteForAll
            "groups/messages: створити",  // Groups.fanout: поштучно, пропускаючи наявні
            "messages: створити",         // Repo: конверт уже лежить — доставлено
            "signals: створити",          // CallEngine.send: лише журнал, другий телефон сигнал уже має
            "wishes: видалити",           // Shared.deleteWish
        ), found)
    }
}
