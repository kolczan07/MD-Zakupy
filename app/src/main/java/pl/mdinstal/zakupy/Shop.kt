package pl.mdinstal.zakupy

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.FormElement
import java.io.IOException
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.CookieManager
import java.net.CookiePolicy
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.util.zip.GZIPInputStream

const val SHOP = "https://sklep-ecsystem.pl"

/** Ceny w groszach. [net] == null oznacza produkt bez ceny (niedostępny). [path] jest stałym kluczem produktu. */
data class Product(
    val path: String,
    val name: String,
    val code: String,
    val image: String?,
    val net: Long?,
    val gross: Long?,
    val canBuy: Boolean,
    /** Numer produktu w sklepie, potrzebny do koszyka. */
    val id: Long? = null,
    /** Produkt z opcjami (np. uchwyt) trzeba dodać do koszyka na stronie sklepu. */
    val options: Boolean = false,
    /** Dostępność, o ile sklep ją pokazuje. */
    val stock: String? = null,
)

/**
 * Pozycja koszyka na koncie w sklepie. [key] to numer produktu, a dla produktu z opcjami skrót nadany przez sklep.
 * null w [key] albo [qty] oznacza, że tej wartości nie dało się odczytać; [debug] opisuje wtedy wiersz.
 */
data class ShopLine(val key: String?, val path: String?, val name: String, val qty: Int?, val debug: String? = null)

/** Docelowa ilość produktu w koszyku sklepu. */
data class Wanted(val key: String, val code: String, val id: Long?, val qty: Int)

class SendResult(val problems: List<String>)

/** Fragment opisu produktu. */
data class DescLine(val text: String, val heading: Boolean = false, val bullet: Boolean = false)

/** Wiersz specyfikacji; [value] == null oznacza nagłówek grupy. */
data class SpecRow(val name: String, val value: String?)

data class ShopFile(val name: String, val url: String)

/** Dane ze strony produktu. */
data class ProductInfo(
    val images: List<String>,
    val features: List<Pair<String, String>>,
    val description: List<DescLine>,
    val spec: List<SpecRow>,
    val files: List<ShopFile>,
    val stock: String? = null,
    /** Np. "Produkt wycofany z oferty". */
    val notice: String? = null,
)

data class Category(val name: String, val url: String)

data class ListPage(
    val products: List<Product>,
    val next: String?,
    val subcategories: List<Category>,
    /** Sklep pokazuje "Zobacz ceny hurtowe" tylko osobom niezalogowanym na konto B2B. */
    val wholesaleHidden: Boolean,
)

val MAIN_CATEGORIES = listOf(
    "Telewizja przemysłowa" to "telewizja-przemyslowa-cctv-1308",
    "Domofony i wideodomofony" to "domofony-i-wideodomofony",
    "Systemy alarmowe" to "systemy-alarmowe",
    "Sieci LAN / WLAN" to "urzadzenia-sieciowe-lan-wlan",
    "Automatyka bramowa" to "automatyka-bramowa",
    "Automatyka budynkowa" to "automatyka-budynkowa-1288",
    "Kontrola dostępu i RCP" to "kontrola-dostepu",
    "Elektrozaczepy, zwory, samozamykacze" to "elektrozaczepy-i-zwory",
    "Zasilacze, UPS, obudowy, przekaźniki" to "zasilacze-i-przekazniki",
    "Akumulatory, baterie, ładowarki" to "akumulator-bateria-alarm-guard-csb-europower-alarmtec-acumax-dynasty-kobe",
    "Przewody i materiały montażowe" to "przewody-kable",
    "Szafy RACK" to "szafy-rack",
    "Nagłośnienie" to "naglosnienie",
    "Systemy ppoż. i oddymiania" to "systemy-p-poz-i-oddymiania",
    "Systemy przywoławcze" to "systemy-przywolawcze",
    "Artykuły dla instalatorów" to "narzedzia-dla-instalatorow",
    "Wyprzedaż i outlet" to "promocje-i-wyprzedaze",
).map { (n, u) -> Category(n, "$SHOP/category/$u") }

/** Czyta listy produktów po strukturze (linki, napisy, "zł"), a nie po klasach CSS, żeby przetrwać zmiany wyglądu sklepu. */
object ShopParser {
    private val PRICE = Regex("""(\d{1,3}(?:[ \u00a0\u202f]?\d{3})*,\d{2})\s*zł(?:\s*(netto|brutto))?""", RegexOption.IGNORE_CASE)
    private val CODE = Regex("""Kod producenta:\s*(.*)""", RegexOption.IGNORE_CASE)
    private val STOCK = Regex("""^(?:Dostępność|Stan magazynowy|Na stanie|W magazynie|Magazyn)\s*:\s*(\S.{0,40})$""", RegexOption.IGNORE_CASE)
    private val NOTICE = Regex("""^(?:produkt wycofany z oferty|zapytaj o cenę|produkt niedostępny)[.!]?$""", RegexOption.IGNORE_CASE)
    private val IMG = Regex("""\.(jpe?g|png|webp)(\?|$)""", RegexOption.IGNORE_CASE)

    private val ADD_ID = Regex("""/basket/add/(\d+)""")
    private val REMOVE_ID = Regex("""/basket/remove/(?:product_id/|id/)?([0-9A-Za-z_-]+)""")

    /**
     * Koszyk ze strony /basket/index. Wiersz, którego nie da się w pełni odczytać, zostaje z pustą ilością,
     * żeby nie blokował pozostałych produktów. Błąd jest dopiero wtedy, gdy nie wiadomo, co w koszyku leży.
     */
    fun basket(html: String, url: String): List<ShopLine> {
        val doc = Jsoup.parse(html, url)
        if (!URL(url).path.startsWith("/basket")) throw unreadable(doc, url)
        val main = doc.selectFirst("main, [role=main]") ?: doc.body()
        val rows = main.select("tr").filter { tr ->
            tr.select("tr").size == 1 && (removeKeyIn(tr) != null || tr.select("a[href]").any { productPath(it) != null } || tr.selectFirst("a:contains(usuń)") != null)
        }.toMutableList<Element>()
        main.allElements.filter { it.closest("tr") == null }.forEach { e -> removeKey(e)?.let { rows += basketRow(e, it) } }
        val lines = rows.distinct().map { row ->
            val links = row.select("a[href]").filter { productPath(it) != null }
            val path = links.firstOrNull()?.let(::productPath)
            val key = removeKeyIn(row)
            if (key == null && path == null) throw unreadable(doc, url)
            val qty = quantity(row)
            ShopLine(
                key, path, links.map { it.text().trim() }.firstOrNull { it.isNotEmpty() } ?: "Produkt $key", qty,
                if (qty == null || key == null) describe(row) else null,
            )
        }.distinctBy { it.key ?: it.path }
        if (lines.isNotEmpty()) return lines
        val saysEmpty = main.allElements.any { e ->
            val t = e.text().replace('\u00a0', ' ')
            t.length < 200 && t.contains("koszyk", true) && Regex("pust|brak produkt|nie ma produkt|nie zawiera", RegexOption.IGNORE_CASE).containsMatchIn(t)
        }
        val hasProducts = html.contains("basket/remove") || main.select("form a[href]").any { productPath(it) != null }
        val isBasket = main.select("h1, h2, h3, li").any { it.text().contains("koszyk", true) }
        if (saysEmpty || isBasket && !hasProducts) return emptyList()
        throw unreadable(doc, url)
    }

    private fun removeKey(e: Element) = e.attributes().firstNotNullOfOrNull { keyFrom(it.value) }

    private fun keyFrom(text: String) = REMOVE_ID.find(text.replace("\\/", "/"))?.groupValues?.get(1)?.takeIf { it !in setOf("product_id", "id", "return") }

    private fun removeKeyIn(row: Element) = row.allElements.firstNotNullOfOrNull(::removeKey) ?: keyFrom(row.outerHtml())

    /** Najbliższy przodek z ilością, w którym jest tylko ta jedna pozycja; bez ilości największy taki przodek. */
    private fun basketRow(a: Element, key: String): Element {
        var best = a
        var el: Element? = a
        while (el != null && el.tagName() !in setOf("body", "main")) {
            if (el.allElements.any { e -> removeKey(e).let { it != null && it != key } }) break
            best = el
            if (quantity(el) != null) break
            el = el.parent()
        }
        return best
    }

    private val COUNT = Regex("""^\s*(\d{1,5})(?:[.,]0+)?\s*(?:szt\.?)?\s*$""", RegexOption.IGNORE_CASE)
    private val COUNT_NAME = Regex("quant|ilo[sś][cć]|count|amount|num", RegexOption.IGNORE_CASE)

    private fun count(s: String) = COUNT.find(s)?.groupValues?.get(1)?.toInt()

    private fun quantity(row: Element): Int? {
        val inputs = row.select("input:not([type=checkbox]):not([type=radio])")
        val visible = inputs.filter { it.attr("type").lowercase() != "hidden" }
        visible.firstNotNullOfOrNull { count(it.attr("value")) }?.let { return it }
        row.select("select option[selected], textarea").firstNotNullOfOrNull { count(it.attr("value").ifEmpty { it.text() }) }?.let { return it }
        inputs.filter { COUNT_NAME.containsMatchIn(it.attr("name") + " " + it.id() + " " + it.className()) }
            .firstNotNullOfOrNull { count(it.attr("value")) }?.let { return it }
        val text = row.text().replace('\u00a0', ' ')
        Regex("""ilość\s*:?\s*(\d{1,5})(?![\d,.])""", RegexOption.IGNORE_CASE).find(text)?.let { return it.groupValues[1].toInt() }
        // Ostatecznie z cen: suma podzielona przez cenę sztuki, tylko gdy wychodzi równo.
        fun price(label: String) = Regex("$label\\s*:?\\s*(\\d[\\d ]*,\\d{2})", RegexOption.IGNORE_CASE).find(text)?.let { grosze(it.groupValues[1]) }?.takeIf { it > 0 }
        val sum = price("suma") ?: return null
        return listOfNotNull(price("brutto"), price("netto")).firstOrNull { sum % it == 0L }?.let { (sum / it).toInt() }
    }

    /** Budowa wiersza koszyka: pola i odnośniki, bez reszty strony. */
    private fun describe(row: Element): String =
        row.tagName() + ": " + row.select("input, select, textarea, button").take(6).joinToString(" ") { "${it.tagName()}[${it.attr("type")},${it.attr("name")},${it.attr("value").take(8)}]" } +
            " " + row.select("a").take(4).joinToString(" ") { it.attr("href").take(60) } + " " + row.text().take(160)

    /** Błąd z opisem budowy strony (bez danych osobowych), żeby ze zrzutu ekranu było wiadomo, co poprawić. */
    private fun unreadable(doc: Document, url: String): IOException {
        val main = doc.selectFirst("main, [role=main]") ?: doc.body()
        val links = Regex("""/basket/[A-Za-z_/]+""").findAll(doc.outerHtml()).map { it.value }.distinct().take(8).joinToString(" ")
        val heads = main.select("h1, h2").map { it.text().take(40) }.take(3).joinToString(" | ")
        return IOException(
            "Nie umiem odczytać koszyka w sklepie\nDla Claude: ${URL(url).path}; [$heads]; tr ${main.select("tr").size}, " +
                "input ${main.select("input").size}, usuń ${main.select("a:contains(usuń)").size}; $links; " +
                (main.selectFirst("a:contains(usuń)")?.let { describe(it.closest("tr") ?: it.parent() ?: it) } ?: ""),
        )
    }

    private val MEDIA = Regex("""/media/products/([0-9a-f]+)/images/[^"'\s?<>(),&]+\.(?:jpe?g|png|webp)(?:\?lm=\d+)?""", RegexOption.IGNORE_CASE)
    private val THUMB = Regex("""/thumbnail/([a-z0-9]+)_(.+)$""", RegexOption.IGNORE_CASE)
    private val LABEL = Regex("""^[•·\s]*([^:]{2,60}):$""")
    private val FILES_URL = Regex("""["'](/[^"'\s]*(?:attachment|zalacznik)[^"'\s]*)["']""", RegexOption.IGNORE_CASE)

    /** Strona pojedynczego produktu. Czego nie ma na stronie, to zostaje puste. */
    fun details(html: String, url: String): ProductInfo {
        val doc = Jsoup.parse(html, url)
        val desc = doc.getElementById("product-tab-desc")
        val spec = doc.getElementById("product-tab-spec")
        return ProductInfo(
            photos(doc), features(doc), desc?.let(::description).orEmpty(),
            spec?.let(::specRows).orEmpty().ifEmpty { desc?.let(::specRows).orEmpty() },
            files(doc),
            stock(doc.selectFirst("main, [role=main]") ?: doc.body()),
            doc.allElements.firstOrNull { NOTICE.matches(it.text().trim()) }?.text()?.trim()?.lowercase()?.replaceFirstChar { it.uppercase() },
        )
    }

    private fun stock(root: Element): String? =
        root.allElements.lastOrNull { STOCK.matches(it.text().trim()) }?.let { STOCK.find(it.text().trim())?.groupValues?.get(1)?.trim() }

    /** Wszystkie zdjęcia tego produktu (wspólny katalog z głównym zdjęciem), każde raz, w największym rozmiarze. */
    private fun photos(doc: Document): List<String> {
        val main = doc.selectFirst("meta[property=og:image]")?.attr("content")?.takeIf { it.isNotBlank() } ?: return emptyList()
        val dir = MEDIA.find(main)?.groupValues?.get(1) ?: return listOf(main)
        val best = LinkedHashMap<String, String>()
        (sequenceOf(main) + MEDIA.findAll(doc.outerHtml().replace("\\/", "/")).filter { it.groupValues[1] == dir }.map { it.value }).forEach { u ->
            val path = u.substringBefore('?')
            val thumb = THUMB.find(path)
            val key = thumb?.groupValues?.get(2) ?: path.substringAfterLast('/')
            if (key !in best || thumb?.groupValues?.get(1).equals("big", true)) best[key] = URL(URL(doc.baseUri()), u).toString()
        }
        return best.values.toList()
    }

    private fun features(doc: Document): List<Pair<String, String>> =
        (doc.selectFirst("main, [role=main]") ?: doc.body()).allElements.asSequence()
            .filter { it.childrenSize() == 2 && it.parents().none { p -> p.id().startsWith("product-tab-") } }
            .mapNotNull { e ->
                val name = LABEL.find(e.child(0).text().trim())?.groupValues?.get(1)?.trim() ?: return@mapNotNull null
                val value = e.child(1).text().trim()
                when {
                    value.isEmpty() || name.startsWith("Cena", true) || name.startsWith("Ilość", true) -> null
                    name.equals("Kod", true) -> "Kod w sklepie" to value
                    // na stronie produktu sklep podaje tu kod kreskowy, a nie symbol producenta
                    name.equals("Kod producenta", true) -> (if (value.matches(Regex("\\d{13}"))) "EAN" else name) to value
                    else -> name to value
                }
            }.distinctBy { it.first }.toList()

    private fun description(pane: Element): List<DescLine> {
        val lines = pane.select("h1, h2, h3, h4, h5, h6, p, li")
            .filter { e -> e.parents().none { it.tagName() == "table" || it.tagName() == "li" } }
            .map { DescLine(it.text().trim(), it.tagName().startsWith("h"), it.tagName() == "li") }
            .filter { it.text.isNotEmpty() }
        if (lines.isNotEmpty()) return lines
        val rest = pane.clone().apply { select("table, script, style").remove() }
        return rest.wholeText().lines().map { it.trim() }.filter { it.isNotEmpty() }.map { DescLine(it) }
    }

    /** Tabele "parametr | wartość". Porównania z większą liczbą kolumn pomijamy, bo nie mieszczą się na telefonie. */
    private fun specRows(pane: Element): List<SpecRow> {
        val rows = pane.select("tr").mapNotNull { tr ->
            val cells = tr.children().filter { it.tagName() == "td" || it.tagName() == "th" }.map(::cellText)
            when {
                cells.size == 1 && cells[0].isNotEmpty() -> SpecRow(cells[0], null)
                cells.size == 2 && cells[0].isNotEmpty() -> SpecRow(cells[0], cells[1])
                else -> null
            }
        }
        // nagłówek bez żadnego wiersza pod sobą nic nie wnosi
        return rows.filterIndexed { i, r -> r.value != null || rows.getOrNull(i + 1)?.value != null }
    }

    private fun cellText(cell: Element): String {
        val items = cell.select("li").map { it.text().trim() }.filter { it.isNotEmpty() }
        return if (items.isEmpty()) cell.text().trim() else items.joinToString("\n")
    }

    fun files(html: String, url: String) = files(Jsoup.parse(html, url))

    private fun files(doc: Document): List<ShopFile> =
        (doc.selectFirst("main, [role=main]") ?: doc.body()).select("a[href*=/attachments/], a[href~=(?i)\\.pdf]").groupBy { it.absUrl("href") }.filterKeys { sameHost(it, doc.baseUri()) }.map { (u, links) ->
            val name = links.map { it.text().trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith("Pobierz", true) }
            ShopFile(name ?: u.substringAfterLast('/').substringBefore('?'), u)
        }

    /** Zakładka "Załączniki" bywa doczytywana osobno; zwraca adresy, pod którymi może leżeć jej treść. */
    fun filePages(html: String, url: String): List<String> {
        val doc = Jsoup.parse(html, url)
        val tabs = doc.select("a[href^=#product-tab]").filter { it.text().contains("łącznik", true) }
        val near = tabs.flatMap { a -> listOfNotNull(a, a.parent()) + doc.getElementById(a.attr("href").drop(1))?.allElements.orEmpty() }
        val fromTags = near.flatMap { e -> e.attributes().filter { it.key.startsWith("data-") }.map { it.value.trim() } }
            .filter { it.startsWith("/") || it.startsWith("http") }
        val fromScripts = doc.select("script").flatMap { s -> FILES_URL.findAll(s.data().replace("\\/", "/")).map { it.groupValues[1] }.toList() }
        return (fromTags + fromScripts).mapNotNull { runCatching { URL(URL(url), it).toString() }.getOrNull() }
            .filter { sameHost(it, url) && !IMG.containsMatchIn(it) && !it.contains("/basket") && !it.contains("/user") }
            .distinct().take(3)
    }

    private fun sameHost(a: String, b: String) = runCatching { URL(a).host == URL(b).host }.getOrDefault(false)

    fun parse(html: String, url: String): ListPage {
        val doc = Jsoup.parse(html, url)
        val groups = LinkedHashMap<String, MutableList<Element>>()
        doc.select("a[href]").forEach { a -> productPath(a)?.let { groups.getOrPut(it) { mutableListOf() }.add(a) } }

        val found = groups.mapNotNull { (path, links) ->
            val title = links.filter { it.text().isNotBlank() }.maxByOrNull { it.text().length } ?: return@mapNotNull null
            val card = card(title, path)
            // Sklep zostawia czasem samą etykietę bez kodu, stąd najgłębszy element, a nie pierwszy z jakimś tekstem dalej.
            val label = card.allElements.lastOrNull { CODE.containsMatchIn(it.text()) }?.text()
            val code = label?.let { CODE.find(it)?.groupValues?.get(1)?.trim() }
            val options = card.select("a").any { it.text().trim().equals("Wybierz opcje", true) }
            val name = title.text().trim()
            val basket = card.selectFirst("a[href*=/basket/add/]")
            val (net, gross) = prices(basket?.let(::priceZone) ?: card)
            Product(
                path, name, cleanCode(code.orEmpty(), name),
                links.firstNotNullOfOrNull(::image) ?: image(card), net, gross, (basket != null || options) && net != null,
                basket?.let { ADD_ID.find(it.attr("href"))?.groupValues?.get(1)?.toLongOrNull() },
                options, stock(card),
            ) to (code != null)
        }
        // Gdy lista ma kody producenta, reszta linków to bloki "polecane" albo stopka.
        val list = if (found.any { it.second }) found.filter { it.second } else found.filter { it.first.net != null }
        return ListPage(
            list.map { it.first }, next(doc), subcategories(doc, url),
            doc.text().contains("Zobacz ceny hurtowe", ignoreCase = true),
        )
    }

    private fun productPath(a: Element): String? {
        val uri = runCatching { URI(a.absUrl("href")) }.getOrNull() ?: return null
        val p = uri.path ?: return null
        if (uri.host != URI(SHOP).host && uri.host != URI(a.baseUri()).host) return null
        return p.takeIf { it.endsWith(".html") && it.count { c -> c == '/' } == 1 }
    }

    /** Największy przodek, w którym jest tylko ten jeden produkt; wystarczy pierwszy z przyciskiem koszyka i ceną. */
    private fun card(start: Element, path: String): Element {
        var best = start
        var el = start
        while (true) {
            val up = el.parent() ?: break
            if (up.tagName() in setOf("body", "main", "html")) break
            if (up.select("a[href]").any { l -> productPath(l).let { it != null && it != path } }) break
            el = up
            best = up
            if (up.selectFirst("a[href*=/basket/add/]") != null && up.text().contains("zł")) break
        }
        return best
    }

    private fun priceZone(basket: Element): Element {
        var el = basket
        while (!PRICE.containsMatchIn(el.text())) el = el.parent() ?: return basket
        return el
    }

    private fun prices(zone: Element): Pair<Long?, Long?> {
        val net = mutableListOf<Long>()
        val gross = mutableListOf<Long>()
        val plain = mutableListOf<Long>()
        zone.allElements.filter { e ->
            PRICE.containsMatchIn(e.text()) && e.children().none { PRICE.containsMatchIn(it.text()) } && !crossedOut(e, zone)
        }.forEach { e ->
            PRICE.findAll(e.text()).forEach { m ->
                val v = grosze(m.groupValues[1])
                when (m.groupValues[2].lowercase()) {
                    "netto" -> net += v
                    "brutto" -> gross += v
                    else -> plain += v
                }
            }
        }
        val n = net.minOrNull() ?: if (gross.isNotEmpty()) plain.minOrNull() else null
        val g = gross.minOrNull() ?: plain.filter { n == null || it >= n }.minOrNull()
        return when {
            n != null -> n to (g ?: percent(n, 123))
            g != null -> BigDecimal(g).multiply(BigDecimal(100)).divide(BigDecimal(123), 0, RoundingMode.HALF_UP).toLong() to g
            else -> null to null
        }
    }

    private fun crossedOut(e: Element, zone: Element): Boolean {
        var el: Element? = e
        while (el != null) {
            if (el.tagName() in setOf("del", "s", "strike") || el.classNames().any { it.contains("old", true) }) return true
            if (el === zone) return false
            el = el.parent()
        }
        return false
    }

    private fun image(root: Element): String? = root.select("img, source").firstNotNullOfOrNull { img ->
        // zdjęcia są doładowywane leniwie, więc adres bywa w data-src, a w src jest zaślepka
        img.attributes().sortedByDescending { it.key.startsWith("data-") }.firstNotNullOfOrNull { at ->
            val v = at.value.trim().substringBefore(" ")
            v.takeIf { IMG.containsMatchIn(it) && !it.startsWith("data:") && !it.contains("blank", true) && !it.contains("load.", true) }
                ?.let { runCatching { URL(URL(img.baseUri()), it).toString() }.getOrNull() }
        }
    }

    private fun next(doc: Document): String? =
        doc.select("a[rel=next], a:matchesOwn(^\\s*[›»]\\s*$)").map { it.absUrl("href") }
            .firstOrNull { it.startsWith("http") && !it.endsWith("#") }

    private fun subcategories(doc: Document, url: String): List<Category> {
        val main = doc.selectFirst("main, [role=main]") ?: return emptyList()
        val here = url.substringBefore('?')
        return main.select("a[href*=/category/]").asSequence()
            .filter { a -> a.parents().none { p -> p.tagName() == "nav" || p.classNames().any { it.contains("breadcrumb", true) } } }
            .map { Category(it.text().trim(), it.absUrl("href")) }
            .filter { it.name.length > 2 && URI(it.url).path.count { c -> c == '/' } == 2 && it.url != here && !here.startsWith(it.url + "/") }
            .distinctBy { it.url }.toList()
    }
}

/** Połączenie ze sklepem: ciasteczka sesji trzyma w pamięci, po wygaśnięciu loguje się ponownie. */
class Shop(private val base: String = SHOP, private val credentials: () -> Pair<String, String>?) {
    private val cookies = CookieManager(null, CookiePolicy.ACCEPT_ORIGINAL_SERVER)
    private var loggedIn = false
    private var lastUse = 0L

    private companion object { const val SESSION_MS = 10 * 60 * 1000L }

    class LoginFailed : IOException("Sklep odrzucił login albo hasło")
    class Response(val url: String, val html: String)

    fun search(query: String) = list("$base/product/search?query=" + URLEncoder.encode(query.trim(), "UTF-8"))

    @Synchronized
    fun list(url: String): ListPage {
        val cred = credentials()
        if (cred != null && !loggedIn) login(cred.first, cred.second)
        val page = get(url).let { ShopParser.parse(it.html, it.url) }
        if (cred == null || !page.wholesaleHidden || !page.products.any { it.net != null }) return page
        // sesja wygasła: jedna próba ponownego logowania
        login(cred.first, cred.second)
        return get(url).let { ShopParser.parse(it.html, it.url) }
    }

    /** Zdjęcia, opis, specyfikacja i pliki ze strony produktu. */
    @Synchronized
    fun details(path: String): ProductInfo {
        // Sesję odświeżamy tak samo jak przed koszykiem, bo samo wejście na stronę przesuwa [lastUse].
        credentials()?.let { (user, pass) -> if (stale()) runCatching { login(user, pass) } }
        val page = get(base + path)
        val info = ShopParser.details(page.html, page.url)
        if (info.files.any { "/attachments/" in it.url }) return info
        val files = ShopParser.filePages(page.html, page.url).asSequence()
            .map { u -> runCatching { request(u, null, ajax = true).let { ShopParser.files(it.html, it.url) } }.getOrDefault(emptyList()) }
            .firstOrNull { it.isNotEmpty() }
        return info.copy(files = (info.files + files.orEmpty()).distinctBy { it.url })
    }

    private fun stale() = !loggedIn || System.currentTimeMillis() - lastUse > SESSION_MS

    /** Koszyk na koncie w sklepie. */
    @Synchronized
    fun accountBasket(): List<ShopLine> {
        // Po przerwie sesja mogła wygasnąć, a wtedy trafilibyśmy do koszyka anonimowego. Lepiej zalogować się od nowa.
        val (user, pass) = credentials() ?: throw IOException("Najpierw zaloguj się do sklepu w Ustawieniach")
        if (stale()) login(user, pass)
        return readBasket()
    }

    private fun readBasket() = get("$base/basket/index").let { ShopParser.basket(it.html, it.url) }

    /**
     * Ustawia w koszyku sklepu ilości podanych produktów (0 = usuń). Innych produktów na koncie nie rusza.
     * Powtórzenie niczego nie dubluje. Na końcu sprawdza, co naprawdę jest w koszyku.
     */
    @Synchronized
    fun sync(wanted: List<Wanted>): SendResult {
        val before = accountBasket()
        val problems = mutableListOf<String>()
        val sent = mutableListOf<Wanted>()
        fun List<ShopLine>.of(w: Wanted, id: Long?) = filter { it.path == w.key || id != null && it.key == id.toString() }
        val ids = HashMap<String, Long?>()
        for (w in wanted) {
            val same = before.of(w, w.id)
            val now = if (same.any { it.qty == null }) null else same.sumOf { it.qty!! }
            if (now == w.qty) continue
            // Zmniejszenie ilości to usunięcie i dodanie od nowa, więc trzeba znać identyfikatory wszystkich pozycji.
            val removable = same.all { it.key != null }
            if (w.qty == 0) {
                if (removable && (w.id != null || same.size == 1)) {
                    same.forEach { get("$base/basket/remove/product_id/${it.key}/return/basket") }
                    sent += w
                    ids[w.key] = w.id
                } else problems += "${w.code}: usuń go w koszyku na stronie sklepu"
                continue
            }
            if (now == null) {
                problems += "${w.code}: jest już w koszyku sklepu, ustaw tam ${w.qty} szt.\nDla Claude: " + same.first { it.qty == null }.debug
                continue
            }
            val found = if (w.id == null) search(w.code).products.firstOrNull { it.path == w.key } else null
            val id = w.id ?: found?.id
            if (id == null || now > w.qty && !removable) {
                problems += w.code + when {
                    // Opcji sami nie wybieramy, bo zmieniają cenę.
                    found?.options == true || same.isNotEmpty() -> ": ${if (found?.options == true) "ma opcje do wyboru, " else ""}ustaw ${w.qty} szt. na stronie sklepu"
                    else -> ": niedostępny w sklepie"
                }
                continue
            }
            if (now > w.qty) same.forEach { get("$base/basket/remove/product_id/${it.key}/return/basket") }
            get("$base/basket/add/$id/${if (now > w.qty) w.qty else w.qty - now}")
            sent += w
            ids[w.key] = id
        }
        if (sent.isEmpty()) return SendResult(problems)
        // Zmiany już poszły, więc kłopot z odczytem to uwaga, a nie błąd: ponowienie mogłoby zdublować produkty.
        val after = try {
            readBasket()
        } catch (e: IOException) {
            return SendResult(problems + ("Wysłane, ale nie umiem tego potwierdzić. Sprawdź koszyk na stronie. " + e.message))
        }
        sent.forEach { w ->
            val lines = after.of(w, ids[w.key])
            val bad = lines.firstOrNull { it.qty == null }
            if (bad != null) problems += "${w.code}: wysłany, ale nie umiem potwierdzić ilości. Sprawdź na stronie.\nDla Claude: ${bad.debug}"
            else lines.sumOf { it.qty!! }.let { q -> if (q != w.qty) problems += "${w.code}: w telefonie ${w.qty}, w sklepie $q" }
        }
        return SendResult(problems)
    }

    /** Wypełnia formularz logowania sklepu razem z jego ukrytymi polami. */
    @Synchronized
    fun login(user: String, password: String) {
        loggedIn = false
        cookies.cookieStore.removeAll()
        val page = get("$base/user/loginUser")
        val form = loginForm(page) ?: throw IOException("Nie znalazłem formularza logowania w sklepie")
        val pass = form.selectFirst("input[type=password]")!!.attr("name")
        val login = form.select("input[type=text], input[type=email], input:not([type])").first()?.attr("name")
            ?: throw IOException("Formularz logowania sklepu się zmienił")
        val data = form.formData().map { it.key() to it.value() }.filter { it.first != pass && it.first != login }.toMutableList()
        data += login to user
        data += pass to password
        form.selectFirst("button[type=submit][name], input[type=submit][name]")?.let { b ->
            if (data.none { it.first == b.attr("name") }) data += b.attr("name") to b.attr("value")
        }
        val action = form.absUrl("action").ifEmpty { page.url }
        val body = data.joinToString("&") { (k, v) -> URLEncoder.encode(k, "UTF-8") + "=" + URLEncoder.encode(v, "UTF-8") }
        val after = request(action, body)
        if (loginForm(after) != null) throw LoginFailed()
        loggedIn = true
    }

    fun forget() {
        loggedIn = false
        cookies.cookieStore.removeAll()
    }

    private fun loginForm(r: Response): FormElement? =
        Jsoup.parse(r.html, r.url).select("form").filterIsInstance<FormElement>()
            .firstOrNull { it.select("input[type=password]").size == 1 }

    fun get(url: String) = request(url, null)

    private fun request(start: String, post: String?, ajax: Boolean = false): Response {
        var url = URL(start)
        var body = post
        repeat(8) {
            // Hasło i ciasteczka idą tylko do sklepu.
            if (url.host != URL(base).host || url.protocol != URL(base).protocol) throw IOException("Sklep przekierował na obcy adres: ${url.host}")
            val c = url.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 15000
            c.readTimeout = 30000
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) MD-Zakupy")
            c.setRequestProperty("Accept-Language", "pl")
            c.setRequestProperty("Accept-Encoding", "gzip")
            if (ajax) c.setRequestProperty("X-Requested-With", "XMLHttpRequest")
            cookies.get(url.toURI(), emptyMap()).forEach { (k, v) -> if (v.isNotEmpty()) c.setRequestProperty(k, v.joinToString("; ")) }
            try {
                body?.let {
                    c.requestMethod = "POST"
                    c.doOutput = true
                    c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                    c.outputStream.use { o -> o.write(it.toByteArray()) }
                }
                val code = c.responseCode
                cookies.put(url.toURI(), c.headerFields.filterKeys { it != null })
                if (code in 300..399) {
                    url = URL(url, c.getHeaderField("Location") ?: throw IOException("HTTP $code"))
                    body = null
                    return@repeat
                }
                lastUse = System.currentTimeMillis()
                if (code !in 200..299) throw IOException("Sklep odpowiedział błędem $code")
                val input = if (c.contentEncoding == "gzip") GZIPInputStream(c.inputStream) else c.inputStream
                return Response(url.toString(), input.use { it.readBytes().toString(Charsets.UTF_8) })
            } finally {
                c.disconnect()
            }
        }
        throw IOException("Za dużo przekierowań")
    }
}

/** Kod produktu; gdy go brak albo zamiast niego jest opis, bierze początek nazwy ("ISC-BPR2-WP12 - Pasywna czujka"). */
fun cleanCode(code: String, name: String): String =
    code.trim().takeIf { it.isNotEmpty() && it.length <= 60 && !it.startsWith("-") } ?: name.substringBefore(" - ").trim()

fun grosze(s: String): Long = s.filter { it.isDigit() }.toLong()

fun percent(v: Long, p: Int): Long =
    BigDecimal(v).multiply(BigDecimal(p)).divide(BigDecimal(100), 0, RoundingMode.HALF_UP).toLong()
