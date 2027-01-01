package ua.dvoie.chat.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** «Передзвонити» зі сповіщення діє одразу, а не за години: застосунок не дзвонить і не вмикає звук сам. */
class SoonTest {
    private var t = 1_000L
    private var wish by Soon<String> { t }

    @Test fun worksRightAway() { wish = "a"; t += 60_000; assertEquals("a", wish); wish = null; assertNull(wish) }
    @Test fun oldWishIsForgotten() { wish = "a"; t += Soon.PATIENCE; assertNull("давнє прохання спрацювало", wish) }
    @Test fun newWishStartsAnew() { wish = "a"; t += Soon.PATIENCE + 1; wish = "b"; assertEquals("b", wish) }
}
