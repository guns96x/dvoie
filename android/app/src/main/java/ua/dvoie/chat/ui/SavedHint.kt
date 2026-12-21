package ua.dvoie.chat.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import ua.dvoie.chat.L
import ua.dvoie.chat.media.FolderSink

/** Тимчасова підказка «Збережено → Відкрити» поверх будь-якого екрана: сама зникає через [SHOW] мс. */
object SavedHint {
    /** [page] — сторінка чату (null — зберегли лише файли). */
    class Saved(val folder: String, val files: Int, val skipped: Int, val page: Uri?)

    private const val SHOW = 10_000L
    val state = mutableStateOf<Saved?>(null)

    fun openPage(ctx: Context, uri: Uri) {
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "text/html").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        i.clipData = android.content.ClipData.newRawUri("", uri)
        runCatching { ctx.startActivity(Intent.createChooser(i, L("Відкрити чат"))) }
            .onFailure { Toast.makeText(ctx, L("Немає застосунку, щоб відкрити"), Toast.LENGTH_SHORT).show() }
    }

    @Composable
    fun BoxScope.Overlay() {
        val ctx = LocalContext.current
        val c = LocalChat.current
        val s = state.value
        val last = remember { arrayOfNulls<Saved>(1) }
        if (s != null) last[0] = s
        LaunchedEffect(s) { if (s != null) { delay(SHOW); if (state.value === s) state.value = null } }
        // Рація розгорнута — внизу її велика кнопка: картка лягала поверх і забирала дотик («тисну, а не говорить», 21.12)
        val radio = ua.dvoie.chat.call.Radio.chat != null && !ua.dvoie.chat.call.Radio.folded
        AnimatedVisibility(s != null, (if (radio) Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 72.dp) else Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 84.dp)).padding(horizontal = 12.dp),
            enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut() + slideOutVertically { it / 2 }) {
            val v = s ?: last[0] ?: return@AnimatedVisibility
            Column(Modifier.fillMaxWidth().glass(Rd.l, strong = true, depth = 16.dp, opaque = true).padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Lu.Check, null, tint = c.accent, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(L("Збережено") + (if (v.skipped > 0) ". " + L("Немає на телефоні: {0}", v.skipped) else ""), color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(L("Завантаження") + " / Dvoie / " + v.folder, color = c.secondary, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton({ state.value = null }) { Icon(Lu.X, L("Закрити"), tint = c.secondary, modifier = Modifier.size(20.dp)) }
                }
                Row(Modifier.padding(top = 6.dp)) {
                    v.page?.let { p -> Act(L("Відкрити чат"), true) { openPage(ctx, p); state.value = null }; Spacer(Modifier.width(8.dp)) }
                    Act(L("Відкрити папку"), v.page == null) { FolderSink.open(ctx, v.folder); state.value = null }
                }
            }
        }
    }

    @Composable
    private fun Act(text: String, main: Boolean, onClick: () -> Unit) {
        val c = LocalChat.current
        Box(Modifier.clip(Rd.s).background(c.accent.copy(alpha = if (main) 1f else 0.16f)).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 9.dp)) {
            Text(text, color = if (main) androidx.compose.ui.graphics.Color.White else c.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
