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
        assertEquals(listOf(ShopLine("15904", "/a.html", "DS-1 - Kamera", 3)), ShopParser.basket(row, "$SHOP/basket/index"))
        assertTrue(ShopParser.basket("<p>Twój koszyk jest pusty</p>", "$SHOP/basket/index").isEmpty())
        assertThrows(java.io.IOException::class.java) { ShopParser.basket("<p>Przerwa techniczna</p>", "$SHOP/basket/index") }
    }

    // Struktura jak na stronie produktu sklep-ecsystem.pl
    private val media = "/media/products/c900de/images"
    private val detail = """<html><head><meta property="og:image" content="$SHOP$media/thumbnail/big_a.jpg?lm=1"></head><body><main>
        <img src="/css/load.gif" data-src="$media/thumbnail/large_a.jpg?lm=1"><img data-src="$media/thumbnail/small_b_2.jpg?lm=2"><a data-full="$media/thumbnail/big_b_2.jpg?lm=2"></a>
        <h1>DS-1 - Kamera</h1><div><div><span>Kod:</span><span>33284</span></div><div><span>Kod producenta:</span><span>6936422132460</span></div></div>
        <div><div>Cena netto: Cena brutto:</div><div><b>1 200,00 zł</b><b>1 476,00 zł</b></div></div>
        <div><div><span>•Producent:</span><span>Hikvision</span></div><div><span>Zasilanie:</span><span>12 VDC, PoE</span></div></div>
        <ul><li><a href="#product-tab-desc">Opis produktu</a></li><li><a href="#product-tab-3" data-url="/product/files/7">Załączniki</a></li></ul>
        <div id="product-tab-desc"><h2><strong>Kamera</strong></h2><p></p><p>Opis <b>kamery</b>.</p><ul><li><p>Waga: 515g</p></li></ul><table><tr><td><p>x</p></td><td>y</td></tr></table></div>
        <div id="product-tab-spec"><table><tr><th colspan="2">DS-1</th></tr><tr><td colspan="2">Kamera</td></tr><tr><td><p>Obiektyw</p></td><td>2.8 mm</td></tr>
        <tr><td>Zasilanie</td><td><ul><li>12 VDC</li><li>PoE</li></ul></td></tr></table><table><tr><td>a</td><td>b</td><td>c</td></tr></table></div>
        <div id="product-tab-3"></div>
        <a href="/inny.html"><img data-src="/media/products/ffff/images/thumbnail/big_x.jpg"></a></main></body></html>"""

    @Test fun readsProductPage() {
        val i = ShopParser.details(detail, "$SHOP/a.html")
        assertEquals(listOf("$SHOP$media/thumbnail/big_a.jpg?lm=1", "$SHOP$media/thumbnail/big_b_2.jpg?lm=2"), i.images)
        assertEquals(listOf("Kod w sklepie" to "33284", "EAN" to "6936422132460", "Producent" to "Hikvision", "Zasilanie" to "12 VDC, PoE"), i.features)
        assertEquals(listOf(DescLine("Kamera", heading = true), DescLine("Opis kamery."), DescLine("Waga: 515g", bullet = true)), i.description)
        assertEquals(listOf(SpecRow("Kamera", null), SpecRow("Obiektyw", "2.8 mm"), SpecRow("Zasilanie", "12 VDC\nPoE")), i.spec)
        assertTrue(i.files.isEmpty())
        assertEquals(listOf("$SHOP/product/files/7"), ShopParser.filePages(detail, "$SHOP/a.html"))
    }

    @Test fun readsProductFiles() {
        val u = "/media/products/c900de/attachments/pl_PL/karta.pdf"
        val html = """<table><tr><td><a href="$u">karta.pdf (240.2 KB)</a></td><td><a href="$u">Pobierz</a></td></tr></table>"""
        assertEquals(listOf(ShopFile("karta.pdf (240.2 KB)", SHOP + u)), ShopParser.files(html, "$SHOP/a.html"))
        assertTrue(ShopParser.details("<p>Przerwa</p>", "$SHOP/a.html").images.isEmpty())
    }

    @Test fun missingCodeAndOptions() {
        // Pusta etykieta kodu i opis w kolejnym elemencie, jak przy czujkach Bosch
        val c = """<div><a href="/isc.html"><img data-src="/media/isc.jpg"></a><div><div><p><a href="/isc.html">ISC-BPR2-WP12 - Pasywna czujka - Bosch</a></p>
            <p>Kod producenta: </p><div>- Pasywny czujnik (PIR)<br>- Zasięg: 12m x 12m</div></div>
            <div><a href="/isc.html">Wybierz opcje</a><div><div>87,33<em>zł</em></div><div>71,00<em>zł</em> netto</div></div></div></div></div>"""
        val p = ShopParser.parse(page(c + card("a", "X", buy(1, "100,00", "81,30"))), "$SHOP/x").products
        assertEquals(listOf("ISC-BPR2-WP12", "X"), p.map { it.code })
        assertEquals(7100L, p[0].net); assertTrue(p[0].options); assertNull(p[0].id); assertFalse(p[1].options)
        assertNull(p[0].stock)
        assertEquals("ISC-1", cleanCode("- Pasywny czujnik", "ISC-1 - Czujka"))
    }

    @Test fun basketLineWithOptions() {
        val row = """<table><tr><td><a href="/isc.html"></a><a href="/basket/remove/product_id/902cb2c3/return/basket">usuń</a></td>
            <td><a href="/isc.html">ISC</a></td><td><input type="text" value="10"></td></tr></table>"""
        assertEquals(listOf(ShopLine("902cb2c3", "/isc.html", "ISC", 10)), ShopParser.basket(row, "$SHOP/basket/index"))
    }

    @Test fun stockNoticeAndPdf() {
        val html = """<main><div><span>Dostępność:</span> <span>12 szt.</span></div><p>PRODUKT WYCOFANY Z OFERTY</p><a href="/uploads/K/karta.pdf">Karta katalogowa</a></main><a href="/regulamin.pdf">Regulamin</a>"""
        val i = ShopParser.details(html, "$SHOP/a.html")
        assertEquals("12 szt.", i.stock); assertEquals("Produkt wycofany z oferty", i.notice)
        assertEquals(listOf(ShopFile("Karta katalogowa", "$SHOP/uploads/K/karta.pdf")), i.files)
    }

    /** Cała synchronizacja na udawanym sklepie. */
    @Test fun syncWithFakeShop() {
        val basket = linkedMapOf("902cb2c3" to 3, "7" to 1)
        val calls = mutableListOf<String>()
        val srv = java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
        fun answer(method: String, u: String): String {
            Regex("/basket/remove/product_id/(\\w+)/").find(u)?.let { basket.remove(it.groupValues[1]); calls += u }
            Regex("/basket/add/(\\d+)/(\\d+)").find(u)?.let { basket.merge(it.groupValues[1], it.groupValues[2].toInt(), Int::plus); calls += u }
            return when {
                u == "/user/loginUser" && method == "GET" -> "<form method=post action=/user/loginUser><input type=text name=l><input type=password name=p></form>"
                u == "/product/search" -> page("""<div><a href="/opt.html">OPT - Czujka</a><p>Kod producenta:</p><a href="/opt.html">Wybierz opcje</a><b>10,00 zł netto</b></div>""")
                u.startsWith("/basket") && basket.isEmpty() -> "Twój koszyk jest pusty"
                else -> "<table>" + basket.entries.joinToString("") { (k, q) ->
                    val path = if (k == "7") "/a.html" else "/isc.html"
                    "<tr><td><a href=/basket/remove/product_id/$k/return/basket>usuń</a><a href=$path>N</a><input type=text value=${if (q < 0) "" else q}></td></tr>"
                } + "</table>"
            }
        }
        kotlin.concurrent.thread(isDaemon = true) {
            while (true) {
                val s = runCatching { srv.accept() }.getOrNull() ?: break
                s.use {
                    val r = it.getInputStream().bufferedReader()
                    val (method, path) = r.readLine().split(" ")
                    val length = generateSequence { r.readLine() }.takeWhile { l -> l.isNotEmpty() }.toList()
                        .firstOrNull { l -> l.startsWith("Content-Length", true) }?.substringAfter(':')?.trim()?.toInt() ?: 0
                    repeat(length) { r.read() }
                    val body = answer(method, path.substringBefore('?')).toByteArray()
                    it.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray() + body)
                }
            }
        }
        try {
            val shop = Shop("http://127.0.0.1:${srv.localPort}") { "u" to "p" }
            assertTrue(shop.sync(listOf(Wanted("/isc.html", "ISC", null, 3))).problems.isEmpty()); assertTrue(calls.isEmpty())
            val r = shop.sync(listOf(Wanted("/a.html", "A", 7, 4), Wanted("/opt.html", "OPT", null, 10), Wanted("/isc.html", "ISC", null, 0)))
            assertEquals(listOf("OPT: ma opcje do wyboru, ustaw 10 szt. na stronie sklepu"), r.problems)
            assertEquals(mapOf("7" to 4), basket)
            // nieczytelna ilość cudzego produktu nie blokuje wysyłki, a własnego nie dubluje
            basket["55"] = -1
            assertTrue(shop.sync(listOf(Wanted("/a.html", "A", 7, 2))).problems.isEmpty()); assertEquals(2, basket["7"])
            basket["7"] = -1; calls.clear()
            assertTrue(shop.sync(listOf(Wanted("/a.html", "A", 7, 5))).problems.single().startsWith("A: jest już")); assertTrue(calls.isEmpty())
        } finally { srv.close() }
    }

    @Test fun basketOtherLayouts() {
        val u = "$SHOP/basket/index"
        val div = """<main><h1>Koszyk</h1><div><div><a href="/a.html">A</a><input type="hidden" value="9"><input type="number" value="2"><button data-url="/basket/remove/product_id/7/return/basket">x</button></div>
            <div><a href="/b.html">B</a><input value="5"><a href="/basket/remove/product_id/8/return/basket">usuń</a></div></div></main>"""
        assertEquals(listOf(ShopLine("7", "/a.html", "A", 2), ShopLine("8", "/b.html", "B", 5)), ShopParser.basket(div, u))
        assertTrue(ShopParser.basket("<main><p>Twój koszyk&nbsp;jest&nbsp;pusty</p></main>", u).isEmpty())
        assertTrue(ShopParser.basket("<main><h1>Koszyk</h1><p>Dodaj coś</p></main>", u).isEmpty())
        // widać produkt, ale nie da się go odczytać: błąd z opisem, a nie pusty koszyk
        val e = assertThrows(java.io.IOException::class.java) { ShopParser.basket("<main><h1>Koszyk</h1><table><tr><td><a href=/x>usuń</a></td></tr></table></main>", u) }
        assertTrue(e.message!!.contains("tr 1"))
        val row = { q: String -> ShopParser.basket("<main><table><tr><th></th></tr><tr><td><a href=/a.html>A</a><a href='#' onclick=\"go('/basket/remove/product_id/7/return/basket')\">usuń</a></td><td>$q</td></tr></table></main>", u).single() }
        assertEquals("7", row("").key); assertNull(row("").qty); assertNotNull(row("").debug)
        assertEquals(10, row("<input value='10,00'>").qty); assertEquals(3, row("<input value='3 szt.'>").qty)
        assertEquals(4, row("<input type=hidden name=quantity[7] value=4>").qty); assertEquals(6, row("ilość: 6").qty)
        assertEquals(10, row("netto: 70,00 zł brutto: 86,10 zł suma: 861,00 zł").qty)
        assertThrows(java.io.IOException::class.java) { ShopParser.basket("<main><h1>Koszyk</h1></main>", "$SHOP/user/loginUser") }
    }
}
