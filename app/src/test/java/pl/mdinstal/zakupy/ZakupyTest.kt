package pl.mdinstal.zakupy

import org.junit.Assert.*
import org.junit.Test

class ZakupyTest {
    // Struktura jak w wynikach wyszukiwania sklep-ecsystem.pl
    private fun card(slug: String, code: String, buy: String) = """
        <div class="p"><div><a href="/group/promocje">Super cena B2B</a><a href="/$slug.html"><img src="/i/blank.gif" data-src="/media/$slug.jpg?lm=1"></a></div>
        <div><div><p><a href="/$slug.html">$code - Kamera 2,8mm - Hikvision</a></p><p>Kod producenta: $code</p><ul><li>Obiektyw: 2.8 mm</li></ul></div>$buy</div></div>"""

    private fun buy(id: Int, g: String, n: String, hidden: Boolean = true) = """<div><a href="$SHOP/basket/add/$id/1">Do koszyka</a>
        <div>${if (hidden) "<div>Zobacz ceny hurtowe</div>" else ""}<div><div>$g<em>zł</em></div><div>$n<em>zł</em> netto</div></div></div></div>"""

    private fun page(body: String) = """<body><header><a href="/webpage/kontakt.html">Kontakt</a><a href="/category/cala">Menu kategorii</a></header>
        <main><ul class="breadcrumb"><li><a href="/category/start-kat">Start kat</a></li></ul><a href="/category/pod-ip">Monitoring IP</a>
        <div>$body</div><a href="#">1</a><a href="/category/kam/2">2</a><a href="/category/kam/2">›</a></main></body>"""

    @Test fun readsProducts() {
        val p = ShopParser.parse(page(card("a", "DS-1/SL", buy(1, "2 933,55", "2 385,00")) + card("b", "DS-2 BLACK", "")), "$SHOP/category/kam")
        assertEquals(listOf("DS-1/SL", "DS-2 BLACK"), p.products.map { it.code })
        val a = p.products[0]
        assertEquals(238500L, a.net); assertEquals(293355L, a.gross); assertTrue(a.canBuy); assertEquals(1L, a.id)
        assertEquals("$SHOP/media/a.jpg?lm=1", a.image)
        assertNull(p.products[1].net); assertFalse(p.products[1].canBuy)
        assertEquals("$SHOP/category/kam/2", p.next)
        assertEquals(listOf("Monitoring IP"), p.subcategories.map { it.name })
        assertTrue(p.wholesaleHidden)
    }

    @Test fun singleResultAndLoggedIn() {
        val p = ShopParser.parse(page(card("a", "X", buy(1, "100,00", "81,30", false))), "$SHOP/product/search?query=x")
        assertEquals(8130L, p.products.single().net); assertFalse(p.wholesaleHidden)
    }

    @Test fun prefersPriceAfterDiscount() {
        val b = """<div><a href="/basket/add/1/1">Do koszyka</a><div><del>649,00 zł netto</del><b>519,20 zł netto</b><i>638,62 zł</i></div></div>"""
        val p = ShopParser.parse(page(card("a", "X", b)), "$SHOP/x").products.single()
        assertEquals(51920L, p.net); assertEquals(63862L, p.gross)
    }

    @Test fun offerSums() {
        val items = listOf(Item("a", "A", "A", null, 10005, 3), Item("w", "Montaż", "", null, 50000, 1, own = true))
        assertEquals(12006L, offerUnit(items[0], 20))
        assertEquals(86018L, offerNet(items, 20)); assertEquals(30015L, shopNet(items))
        assertEquals("1\u00a0234\u00a0567,05\u00a0zł", money(123456705))
        assertEquals(123450L, parseMoney("1 234,5")); assertNull(parseMoney("abc")); assertNull(parseMoney("-5"))
    }

    @Test fun readsShopBasket() {
        val row = """<table><tr><td><a href="/a.html"><img src="/a.jpg"></a><a href="/basket/remove/product_id/15904/return/basket">usuń</a></td>
            <td>kod: 30956</td><td><a href="/a.html">DS-1 - Kamera</a></td><td>ilość <input type="hidden" value="9"><input type="text" value="3"></td></tr></table>"""
        assertEquals(listOf(ShopLine(15904, "DS-1 - Kamera", 3)), ShopParser.basket(row, "$SHOP/basket/index"))
        assertTrue(ShopParser.basket("<p>Twój koszyk jest pusty</p>", "$SHOP/basket/index").isEmpty())
        assertThrows(java.io.IOException::class.java) { ShopParser.basket("<p>Przerwa techniczna</p>", "$SHOP/basket/index") }
    }
}
