package pl.mdinstal.zakupy

import java.time.LocalDate
import java.time.format.DateTimeFormatter

enum class PdfKind(val title: String, val file: String, val hint: String) {
    OFERTA("Oferta dla klienta", "Oferta", "Ceny z marżą, bez cen zakupu"),
    LISTA("Lista zakupów", "Lista zakupow", "Dla nas: kratki do odhaczania i ceny ze sklepu"),
    ZAMOWIENIE("Zamówienie do EC System", "Zamowienie EC System", "Kody, ilości i Twoje ceny dla handlowca"),
}

enum class Align { LEFT, RIGHT, CENTER }

/** Powierzchnia do rysowania strony A4 (595 x 842 pt). Na telefonie to PdfDocument, w testach obrazek. */
interface Sheet {
    fun newPage()
    fun width(s: String, size: Float, bold: Boolean): Float
    fun text(s: String, x: Float, y: Float, size: Float, bold: Boolean, color: Int)
    fun fill(x: Float, y: Float, w: Float, h: Float, color: Int)
    fun box(x: Float, y: Float, s: Float, color: Int)
    /** Rysuje logo o wysokości [h]; zwraca false, gdy logo nie ustawiono. */
    fun logo(x: Float, y: Float, h: Float): Boolean
}

private const val INK = 0xFF151A27.toInt()
private const val GRAY = 0xFF5B6478.toInt()
private const val BLUE = 0xFF1D4ED8.toInt()
private const val PALE = 0xFFEEF2FB.toInt()
private const val RULE = 0xFFD9DEE9.toInt()
private const val WHITE = 0xFFFFFFFF.toInt()

private const val L = 40f
private const val R = 555f
private const val BOTTOM = 790f

private class Col(val head: String, val right: Float, val left: Float = right, val align: Align = Align.RIGHT)

/** Układa dokument na stronach. */
class DocWriter(private val s: Sheet, private val company: Company) {
    private var y = 0f
    private var page = 0
    private var footer = ""

    private fun put(t: String, x: Float, size: Float, bold: Boolean = false, color: Int = INK, align: Align = Align.LEFT, at: Float = y) {
        val w = if (align == Align.LEFT) 0f else s.width(t, size, bold)
        s.text(t, when (align) { Align.LEFT -> x; Align.RIGHT -> x - w; Align.CENTER -> x - w / 2 }, at, size, bold, color)
    }

    fun wrap(t: String, max: Float, size: Float, bold: Boolean): List<String> = t.lines().flatMap { line ->
        val out = mutableListOf<String>()
        var cur = ""
        for (word in line.split(' ')) {
            var w = word
            val joined = if (cur.isEmpty()) w else "$cur $w"
            if (s.width(joined, size, bold) <= max) { cur = joined; continue }
            if (cur.isNotEmpty()) out += cur
            while (w.length > 1 && s.width(w, size, bold) > max) { // długi kod bez spacji
                var n = w.length
                while (n > 1 && s.width(w.take(n), size, bold) > max) n--
                out += w.take(n)
                w = w.drop(n)
            }
            cur = w
        }
        out + cur
    }

    private fun startPage() {
        s.newPage()
        page++
        put(footer, L, 8f, color = GRAY, at = 818f)
        put("Strona $page", R, 8f, color = GRAY, align = Align.RIGHT, at = 818f)
        y = 50f
    }

    private fun ensure(h: Float, onNew: () -> Unit = {}) {
        if (y + h > BOTTOM) { startPage(); onNew() }
    }

    fun write(kind: PdfKind, items: List<Item>, offer: Offer, date: LocalDate) {
        val fmt = DateTimeFormatter.ofPattern("dd.MM.yyyy")
        footer = "${company.name}  |  ${kind.title}  |  ${date.format(fmt)}"
        startPage()
        header(kind, date.format(fmt))
        when (kind) {
            PdfKind.OFERTA -> offer(items, offer, date.plusDays(offer.validDays.toLong()).format(fmt))
            PdfKind.LISTA -> shopping(items.filterNot { it.own }, offer)
            PdfKind.ZAMOWIENIE -> order(items.filterNot { it.own }, offer)
        }
    }

    private fun header(kind: PdfKind, date: String) {
        y = 40f
        var top = 52f
        if (s.logo(L, 32f, 40f)) top = 86f else put("MD-INSTAL", L, 22f, true, BLUE, at = 52f).also { top = 68f }
        put(if (kind == PdfKind.OFERTA) "OFERTA" else kind.title, R, 20f, true, align = Align.RIGHT, at = 52f)
        put("Data: $date", R, 9.5f, color = GRAY, align = Align.RIGHT, at = 68f)
        y = top
        if (kind != PdfKind.LISTA) {
            val lines = listOf(
                company.name, company.address, company.nip.takeIf { it.isNotBlank() }?.let { "NIP: $it" }.orEmpty(),
                listOf(company.phone, company.email).filter { it.isNotBlank() }.joinToString("  |  "),
            ).filter { it.isNotBlank() }
            lines.forEachIndexed { i, t -> put(t, L, 9.5f, i == 0, if (i == 0) INK else GRAY); y += 13f }
        }
        y = maxOf(y, 78f) + 6f
        s.fill(L, y, R - L, 1.5f, BLUE)
        y += 24f
    }

    private fun block(label: String, text: String) {
        if (text.isBlank()) return
        put(label, L, 9f, color = GRAY); y += 14f
        wrap(text, R - L, 11f, false).forEach { ensure(15f); put(it, L, 11f); y += 15f }
        y += 8f
    }

    private fun head(cols: List<Col>) {
        s.fill(L, y, R - L, 22f, BLUE)
        cols.forEach { c -> put(c.head, if (c.align == Align.LEFT) c.left else c.right, 9f, true, WHITE, c.align, y + 14.5f) }
        y += 22f
    }

    /** Wiersze z zawijaną nazwą; nagłówek tabeli powtarza się na każdej stronie. */
    private fun table(cols: List<Col>, nameCol: Int, nameWidth: Float, rows: List<Triple<String, String, List<String?>>>, checkbox: Boolean = false) {
        head(cols)
        rows.forEachIndexed { n, (code, name, cells) ->
            val codeLines = if (code.isBlank()) emptyList() else wrap(code, nameWidth, 10f, true)
            val nameLines = if (name.isBlank()) emptyList() else wrap(name, nameWidth, 9f, false)
            val h = codeLines.size * 13f + nameLines.size * 11.5f + 12f
            ensure(h) { head(cols) }
            if (n % 2 == 1) s.fill(L, y, R - L, h, PALE)
            var ty = y + 15f
            codeLines.forEach { put(it, cols[nameCol].left, 10f, true, at = ty); ty += 13f }
            nameLines.forEach { put(it, cols[nameCol].left, 9f, color = GRAY, at = ty - 1f); ty += 11.5f }
            cells.forEachIndexed { i, t -> if (t != null) cols[i].let { c -> put(t, if (c.align == Align.LEFT) c.left else c.right, 10f, align = c.align, at = y + 15f) } }
            if (checkbox) s.box(L + 6f, y + 6f, 11f, GRAY)
            y += h
        }
        s.fill(L, y, R - L, 0.8f, RULE)
        y += 20f
    }

    private fun total(label: String, value: String, strong: Boolean = false) {
        if (strong) s.fill(330f, y - 14f, R - 330f, 22f, PALE)
        put(label, 338f, if (strong) 12f else 10f, strong, if (strong) INK else GRAY)
        put(value, R - 8f, if (strong) 12f else 10f, strong, align = Align.RIGHT)
        y += if (strong) 26f else 18f
    }

    private fun offer(items: List<Item>, o: Offer, valid: String) {
        block("Dla", listOf(o.client, o.address).filter { it.isNotBlank() }.joinToString("\n"))
        table(
            listOf(Col("Lp.", 0f, L + 6f, Align.LEFT), Col("Nazwa", 0f, 68f, Align.LEFT), Col("Ilość", 380f), Col("Cena netto", 462f), Col("Wartość netto", R - 8f)),
            1, 268f,
            items.mapIndexed { i, it ->
                val u = offerUnit(it, o.margin)
                // nazwa w sklepie zaczyna się od kodu, więc nie powtarzamy go dwa razy
                Triple(it.code.ifBlank { it.name }, shortName(it), listOf("${i + 1}", null, "${it.qty}", money(u), money(u * it.qty)))
            },
        )
        val net = offerNet(items, o.margin)
        val vat = percent(net, o.vat)
        ensure(76f)
        total("Razem netto", money(net))
        total("VAT ${o.vat}%", money(vat))
        total("Do zapłaty brutto", money(net + vat), true)
        y += 8f
        block("Uwagi", o.notes)
        ensure(16f)
        put("Oferta ważna do $valid.", L, 10f, color = GRAY)
    }

    private fun shopping(items: List<Item>, o: Offer) {
        block("Budowa / klient", listOf(o.client, o.address).filter { it.isNotBlank() }.joinToString(", "))
        table(
            listOf(Col("", 0f, L, Align.LEFT), Col("Produkt", 0f, 66f, Align.LEFT), Col("Ilość", 392f), Col("Netto/szt.", 470f), Col("Razem netto", R - 8f)),
            1, 280f,
            items.map { Triple(it.code, shortName(it), listOf(null, null, "${it.qty}", money(it.net), money(it.net * it.qty))) },
            checkbox = true,
        )
        ensure(40f)
        total("Razem netto", money(shopNet(items)), true)
    }

    private fun order(items: List<Item>, o: Offer) {
        block("Odbiorca zamówienia", "EC System (ELTCRAC SYSTEM Sp. z o.o.)")
        table(
            listOf(Col("Lp.", 0f, L + 6f, Align.LEFT), Col("Kod producenta i nazwa", 0f, 68f, Align.LEFT), Col("Ilość", 392f), Col("Netto/szt.", 470f), Col("Razem netto", R - 8f)),
            1, 278f,
            items.mapIndexed { i, it -> Triple(it.code, shortName(it), listOf("${i + 1}", null, "${it.qty}", money(it.net), money(it.net * it.qty))) },
        )
        ensure(60f)
        total("Razem netto", money(shopNet(items)), true)
        y += 4f
        wrap("Ceny odczytane ze sklepu sklep-ecsystem.pl po zalogowaniu na konto firmy. Prosimy o potwierdzenie cen i dostępności.", R - L, 9.5f, false)
            .forEach { put(it, L, 9.5f, color = GRAY); y += 13f }
    }

    private fun shortName(i: Item) = if (i.code.isBlank()) "" else i.name.removePrefix(i.code).trimStart(' ', '-', '–', '|').ifBlank { i.name }
}
