package ua.dvoie.chat.ui

import ua.dvoie.chat.L

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import ua.dvoie.chat.MainActivity
import ua.dvoie.chat.data.Updater

/** Одна дія для кнопки оновлення залежно від стану: завантажити → встановити. */
fun updateAction(ctx: android.content.Context, scope: kotlinx.coroutines.CoroutineScope, st: Updater.State) {
    when (st) {
        is Updater.State.Available -> scope.launch { Updater.download(ctx, st.info) }
        is Updater.State.Failed -> st.info?.let { i -> scope.launch { Updater.download(ctx, i) } } ?: scope.launch { Updater.check() }
        is Updater.State.Ready ->
            if (Updater.canInstall(ctx)) Updater.install(ctx, st.file) else Updater.openInstallPermission(ctx)
        else -> scope.launch { Updater.check() }
    }
}

/** Банер угорі списку чатів, коли вийшла нова версія. */
@Composable
fun UpdateBanner() {
    val ctx = LocalContext.current
    val view = LocalView.current
    val c = LocalChat.current
    val scope = rememberCoroutineScope()
    val st by Updater.state.collectAsState()
    val pending by MainActivity.pendingUpdate

    LaunchedEffect(Unit) { Updater.check() }
    // Відкрито зі сповіщення — одразу завантажуємо.
    LaunchedEffect(pending, st) {
        if (pending && st is Updater.State.Available) {
            MainActivity.pendingUpdate.value = false
            Updater.download(ctx, (st as Updater.State.Available).info)
        }
    }
    // Щойно завантажилось — відкриваємо встановлення (якщо дозвіл уже є).
    LaunchedEffect(st) {
        val s = st
        if (s is Updater.State.Ready && Updater.canInstall(ctx)) Updater.install(ctx, s.file)
    }

    val show = st is Updater.State.Available || st is Updater.State.Downloading || st is Updater.State.Ready || st is Updater.State.Failed
    // Переїзд у Google Play: на сайті в version.json з'явилось поле «play» — сайтова версія кличе туди
    // (той самий ключ підпису: Play ставить поверх, листування лишається; далі оновлює Play).
    val play by Updater.playUrl.collectAsState()
    val playUrl = play
    if (!ua.dvoie.chat.BuildConfig.PLAY && playUrl != null && !show) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(RoundedCornerShape(20.dp))
                .background(c.brand).clickable {
                    Haptic.tick(view)
                    val market = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("market://details?id=" + ctx.packageName))
                        .setPackage("com.android.vending").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { ctx.startActivity(market) }.onFailure {
                        runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(playUrl))) }
                    }
                }.padding(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Lu.Download, null, tint = Color.White)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(L("Dvoie тепер у Google Play"), color = Color.White, fontWeight = FontWeight.SemiBold)
                    Text(L("Встановіть звідти — листування збережеться, а оновлення приходитимуть через Play"),
                        color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp)
                }
            }
        }
        return
    }
    AnimatedVisibility(show, enter = expandVertically() + fadeIn()) {
        val (title, sub) = when (val s = st) {
            is Updater.State.Available -> L("Нова версія {0}", s.info.name) to (s.info.notes.ifBlank { L("Натисніть, щоб оновити") })
            is Updater.State.Downloading -> L("Завантаження {0}…", s.info.name) to "${(s.progress * 100).toInt()}%"
            is Updater.State.Ready ->
                L("Готово до встановлення") to (if (Updater.canInstall(ctx)) L("Натисніть «Встановити»") else L("Дозвольте Dvoie встановлювати оновлення (один раз)"))
            is Updater.State.Failed -> L("Оновлення не вдалося") to s.message
            else -> "" to ""
        }
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(RoundedCornerShape(20.dp))
                .background(c.brand).clickable { Haptic.tick(view); updateAction(ctx, scope, st) }.padding(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Lu.Download, null, tint = Color.White)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text(sub, color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                if (st !is Updater.State.Downloading) {
                    Text(
                        when (st) { is Updater.State.Ready -> L("Встановити"); is Updater.State.Failed -> L("Ще раз"); else -> L("Оновити") },
                        color = c.accent, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                        modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(Color.White).padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }
            }
            val s = st
            if (s is Updater.State.Downloading) {
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { s.progress }, modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                    color = Color.White, trackColor = Color.White.copy(alpha = 0.3f)
                )
            }
        }
    }
}
