package pl.mdinstal.zakupy

/** Pozycja koszyka. [own] to pozycja wpisana ręcznie (np. robocizna): trafia tylko do oferty, bez marży. */
data class Item(
    val key: String,
    val name: String,
    val code: String,
    val image: String?,
    val net: Long,
    val qty: Int,
    val own: Boolean = false,
    val id: Long? = null,
)

data class Offer(val client: String = "", val address: String = "", val margin: Int = 20, val vat: Int = 23, val validDays: Int = 14, val notes: String = "")

data class Company(
    val name: String = "MD-INSTAL Marcin Kołak Daniel Ostolski s.c.",
    val address: String = "",
    val nip: String = "",
    val phone: String = "",
    val email: String = "",
)

fun money(g: Long): String {
    val zl = (g / 100).toString().reversed().chunked(3).joinToString("\u00a0").reversed()
    return "$zl,${(g % 100).toString().padStart(2, '0')}\u00a0zł"
}

/** "1 234,5" -> 123450; null, gdy to nie kwota. */
fun parseMoney(s: String): Long? =
    s.filterNot { it.isWhitespace() || it == '\u00a0' }.replace(',', '.').toBigDecimalOrNull()
        ?.takeIf { it.signum() >= 0 && it.precision() - it.scale() < 10 }
        ?.movePointRight(2)?.setScale(0, java.math.RoundingMode.HALF_UP)?.toLong()

fun offerUnit(i: Item, margin: Int): Long = if (i.own) i.net else percent(i.net, 100 + margin)

fun offerNet(items: List<Item>, margin: Int): Long = items.sumOf { offerUnit(it, margin) * it.qty }

fun shopNet(items: List<Item>): Long = items.filterNot { it.own }.sumOf { it.net * it.qty }
