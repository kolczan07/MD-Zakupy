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
)

/** Pozycja koszyka na koncie w sklepie. */
data class ShopLine(val id: Long, val name: String, val qty: Int)

/** Docelowa ilość produktu w koszyku sklepu. */
data class Wanted(val key: String, val code: String, val id: Long?, val qty: Int)

class SendResult(val problems: List<String>)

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
    private val CODE = Regex("""Kod producenta:\s*(.+)""", RegexOption.IGNORE_CASE)
    private val IMG = Regex("""\.(jpe?g|png|webp)(\?|$)""", RegexOption.IGNORE_CASE)

    private val ADD_ID = Regex("""/basket/add/(\d+)""")
    private val REMOVE_ID = Regex("""/basket/remove/product_id/(\d+)""")

    /** Koszyk ze strony /basket/index. Gdy strona wygląda inaczej niż zwykle, zgłasza błąd zamiast udawać pusty koszyk. */
    fun basket(html: String, url: String): List<ShopLine> {
        val doc = Jsoup.parse(html, url)
        val lines = doc.select("a[href*=/basket/remove/product_id/]").mapNotNull { a ->
            val id = REMOVE_ID.find(a.attr("href"))?.groupValues?.get(1)?.toLongOrNull() ?: return@mapNotNull null
            val row = a.closest("tr") ?: throw IOException("Nie umiem odczytać koszyka w sklepie")
            val qty = row.select("input:not([type=hidden])").firstNotNullOfOrNull { it.attr("value").trim().toIntOrNull() }
                ?: throw IOException("Nie umiem odczytać ilości w koszyku sklepu")
            val name = row.select("a[href]").filter { productPath(it) != null }.map { it.text().trim() }.firstOrNull { it.isNotEmpty() }
            ShopLine(id, name ?: "Produkt $id", qty)
        }.distinctBy { it.id }
        if (lines.isEmpty() && !doc.text().contains("koszyk jest pusty", ignoreCase = true)) throw IOException("Nie umiem odczytać koszyka w sklepie")
        return lines
    }

    fun parse(html: String, url: String): ListPage {
        val doc = Jsoup.parse(html, url)
        val groups = LinkedHashMap<String, MutableList<Element>>()
        doc.select("a[href]").forEach { a -> productPath(a)?.let { groups.getOrPut(it) { mutableListOf() }.add(a) } }

        val found = groups.mapNotNull { (path, links) ->
            val title = links.filter { it.text().isNotBlank() }.maxByOrNull { it.text().length } ?: return@mapNotNull null
            val card = card(title, path)
            val label = card.allElements.lastOrNull { CODE.containsMatchIn(it.text()) }?.text()
            val code = label?.let { CODE.find(it)?.groupValues?.get(1)?.trim() }
            val name = title.text().trim()
            val basket = card.selectFirst("a[href*=/basket/add/]")
            val (net, gross) = prices(basket?.let(::priceZone) ?: card)
            Product(
                path, name, code ?: name.substringBefore(" - ").trim(),
                links.firstNotNullOfOrNull(::image) ?: image(card), net, gross, basket != null && net != null,
                basket?.let { ADD_ID.find(it.attr("href"))?.groupValues?.get(1)?.toLongOrNull() },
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

    /** Koszyk na koncie w sklepie. */
    @Synchronized
    fun accountBasket(): List<ShopLine> {
        // Po przerwie sesja mogła wygasnąć, a wtedy trafilibyśmy do koszyka anonimowego. Lepiej zalogować się od nowa.
        val (user, pass) = credentials() ?: throw IOException("Najpierw zaloguj się do sklepu w Ustawieniach")
        if (!loggedIn || System.currentTimeMillis() - lastUse > SESSION_MS) login(user, pass)
        return readBasket()
    }

    private fun readBasket() = get("$base/basket/index").let { ShopParser.basket(it.html, it.url) }

    /**
     * Ustawia w koszyku sklepu ilości podanych produktów (0 = usuń). Innych produktów na koncie nie rusza.
     * Powtórzenie niczego nie dubluje. Na końcu sprawdza, co naprawdę jest w koszyku.
     */
    @Synchronized
    fun sync(wanted: List<Wanted>): SendResult {
        val before = accountBasket().associate { it.id to it.qty }
        val problems = mutableListOf<String>()
        val known = mutableListOf<Pair<Wanted, Long>>()
        for (w in wanted) {
            val id = w.id ?: search(w.code).products.firstOrNull { it.path == w.key }?.id
            if (id == null) {
                if (w.qty > 0) problems += "${w.code}: niedostępny w sklepie"
                continue
            }
            known += w to id
            val now = before[id] ?: 0
            if (now > w.qty) get("$base/basket/remove/product_id/$id/return/basket")
            val add = if (now > w.qty) w.qty else w.qty - now
            if (add > 0) get("$base/basket/add/$id/$add")
        }
        val after = readBasket().associate { it.id to it.qty }
        known.forEach { (w, id) ->
            val q = after[id] ?: 0
            if (q != w.qty) problems += "${w.code}: w telefonie ${w.qty}, w sklepie $q"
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

    private fun request(start: String, post: String?): Response {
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

fun grosze(s: String): Long = s.filter { it.isDigit() }.toLong()

fun percent(v: Long, p: Int): Long =
    BigDecimal(v).multiply(BigDecimal(p)).divide(BigDecimal(100), 0, RoundingMode.HALF_UP).toLong()
