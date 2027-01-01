package ua.dvoie.chat.journeys

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/** Рух теми розчиняється в нерухомій картинці сумішшю двох шарів ([ua.dvoie.chat.ui.liveScene]). На Android 8–9 шари малює інша частина системи: чи не блимне там. */
@RunWith(AndroidJUnit4::class)
class MeldTest {
    @get:Rule val rule = createEmptyComposeRule()

    /** Дві однакові напівпрозорі картинки, змішані навпіл, — та сама картинка: ні темніше, ні світліше. */
    @Test fun halfAndHalfIsTheSame() = J.launchFake().use { sc ->
        val ink = Color(0xFF2040C0)
        sc.onActivity { a -> a.setContentView(ComposeView(a).apply { setContent { Row(Modifier.testTag("meld").background(Color.White)) {
            Spacer(Modifier.size(60.dp).drawWithCache {
                fun pic() = obtainGraphicsLayer().apply { compositingStrategy = CompositingStrategy.Offscreen; record { drawRect(ink, alpha = .6f) } }
                val flat = pic(); val live = pic(); val blend = obtainGraphicsLayer().apply { compositingStrategy = CompositingStrategy.Offscreen }
                onDrawBehind { flat.alpha = .5f; live.alpha = .5f; live.blendMode = BlendMode.Plus; blend.record { drawLayer(flat); drawLayer(live) }; drawLayer(blend) }
            })
            Spacer(Modifier.size(60.dp).drawWithCache { onDrawBehind { drawRect(ink, alpha = .6f) } })
        } } }) }
        rule.waitForIdle(); val p = rule.onNodeWithTag("meld").captureToImage().toPixelMap(); val m = p[p.width / 4, p.height / 2]; val s = p[p.width * 3 / 4, p.height / 2]
        assertTrue("суміш $m, а має бути $s", abs(m.red - s.red) < .03f && abs(m.green - s.green) < .03f && abs(m.blue - s.blue) < .03f)
    }
}
