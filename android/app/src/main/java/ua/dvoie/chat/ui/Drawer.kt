package ua.dvoie.chat.ui

import ua.dvoie.chat.L

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.StickyNote2
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import ua.dvoie.chat.data.Repo

/**
 * Бокове меню списку чатів: зверху профіль, далі «Наше» (спільні функції пари),
 * а налаштування — окремо внизу, під шестернею.
 */
@Composable
fun AppDrawer(onClose: () -> Unit = {}, onNavigate: (String) -> Unit) {
    val c = LocalChat.current
    val me = Firebase.auth.currentUser
    val meP by Repo.me.collectAsState()
    ModalDrawerSheet(
        drawerContainerColor = Aurora.base(c),
        drawerShape = RoundedCornerShape(topEnd = 26.dp, bottomEnd = 26.dp),
        // Не ширше 80% екрана: збоку завжди видно чат — тап туди закриває меню (на великому масштабі шрифту теж).
        modifier = Modifier.width(minOf(300.dp, androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp * 0.8f)),
    ) {
        Column(Modifier.fillMaxHeight().auroraStatic(c)) {
            // Профіль — компактно, в один рядок, на «сяйві» без суцільної смуги
            Row(
                Modifier.fillMaxWidth().statusBarsPadding()
                    .padding(start = 14.dp, end = 12.dp, top = 14.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable { onNavigate("settings") }.padding(4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.brandFill(CircleShape, c).padding(2.dp).clip(CircleShape).background(Aurora.base(c)).padding(2.dp)) {
                        Avatar(meP?.name ?: me?.displayName ?: "", meP?.photo, me?.uid ?: "", 48.dp)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(meP?.name ?: me?.displayName ?: "", color = c.text, fontSize = if (c.layout != Layout.CLASSIC) 19.sp else 17.sp, fontWeight = FontWeight.SemiBold,
                            fontFamily = if (c.layout != Layout.CLASSIC) LocalDisplayFont.current else null,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(me?.email ?: "", color = c.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Box(Modifier.size(38.dp).glass(CircleShape, depth = 6.dp).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
                    Icon(Lu.X, L("Закрити меню"), tint = c.text, modifier = Modifier.size(19.dp))
                }
            }

            if (c.layout == Layout.CLASSIC) Text(L("ІНСТРУМЕНТИ"), color = c.secondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp,
                modifier = Modifier.padding(start = 24.dp, top = 18.dp, bottom = 6.dp))
            else Spacer(Modifier.height(14.dp))
            DrawerItem(Lu.StickyNote, L("Спільне"), L("Нотатки, покупки, нагадування"),
                listOf(Color(0xFFFFB86B), Color(0xFFFF7A59))) { onNavigate("notes") }
            DrawerItem(Lu.Gift, L("Список бажань"), L("Ідеї подарунків, таємне бронювання"),
                listOf(Color(0xFFFF7EB3), Color(0xFFE5508C))) { onNavigate("wishes") }

            Spacer(Modifier.weight(1f))
            Box(Modifier.padding(horizontal = 20.dp).fillMaxWidth().height(0.6.dp).background(c.divider))
            Row(
                Modifier.fillMaxWidth().clickable { onNavigate("settings") }.padding(horizontal = 24.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Lu.Settings, null, tint = c.secondary, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(18.dp))
                Text(L("Налаштування"), color = c.text, fontSize = 16.sp, modifier = Modifier.weight(1f))
            }
            Text("Dvoie ${ua.dvoie.chat.data.Updater.currentName}", color = c.secondary, fontSize = 12.sp,
                modifier = Modifier.navigationBarsPadding().padding(start = 24.dp, bottom = 14.dp))
        }
    }
}

@Composable
private fun DrawerItem(icon: ImageVector, title: String, sub: String, g: List<Color>, onClick: () -> Unit) {
    val c = LocalChat.current
    val flat = c.layout != Layout.CLASSIC
    Row(
        Modifier.padding(horizontal = 10.dp, vertical = if (flat) 4.dp else 0.dp).fillMaxWidth()
            .then(if (flat) Modifier.clip(RoundedCornerShape(22.dp)).background(c.card) else Modifier.clip(RoundedCornerShape(16.dp)))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = if (flat) 14.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (flat) IconTile(icon, g.last())
        else Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(Brush.linearGradient(g)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = c.text, fontSize = 16.sp, fontWeight = if (flat) FontWeight.SemiBold else FontWeight.Medium, fontFamily = if (flat) LocalDisplayFont.current else null)
            Text(sub, color = c.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
