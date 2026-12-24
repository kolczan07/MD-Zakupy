@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package pl.mdinstal.zakupy

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Card(
    modifier.fillMaxWidth(),
    shape = MaterialTheme.shapes.medium,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
) { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content) }

@Composable
fun Field(
    label: String,
    value: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
    keyboard: KeyboardType = KeyboardType.Text,
    lines: Int = 1,
    visual: VisualTransformation = VisualTransformation.None,
    onChange: (String) -> Unit,
) = OutlinedTextField(
    value = value,
    onValueChange = onChange,
    label = { Text(label) },
    modifier = modifier,
    keyboardOptions = KeyboardOptions(keyboardType = keyboard),
    visualTransformation = visual,
    singleLine = lines == 1,
    minLines = lines,
    shape = MaterialTheme.shapes.small,
)

@Composable
private fun Photo(url: String?, modifier: Modifier = Modifier.size(88.dp)) = Box(
    modifier.clip(RoundedCornerShape(12.dp)).background(Color.White),
    contentAlignment = Alignment.Center,
) {
    if (url == null) Icon(Icons.Default.Videocam, null, tint = Color(0xFF9AA3B5))
    else AsyncImage(url, null, Modifier.fillMaxSize().padding(4.dp), contentScale = ContentScale.Fit)
}

@Composable
fun Stepper(n: Int, onChange: (Int) -> Unit) {
    var edit by remember { mutableStateOf(false) }
    Row(
        Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton({ onChange(n - 1) }) { Icon(if (n == 1) Icons.Default.Delete else Icons.Default.Remove, "Mniej") }
        Text("$n", Modifier.clickable { edit = true }.padding(horizontal = 6.dp, vertical = 8.dp), fontWeight = FontWeight.Bold)
        IconButton({ onChange(n + 1) }) { Icon(Icons.Default.Add, "Więcej") }
    }
    if (edit) {
        var text by remember { mutableStateOf("$n") }
        AlertDialog(
            onDismissRequest = { edit = false },
            title = { Text("Ilość") },
            text = { Field("Sztuk", text, keyboard = KeyboardType.Number) { v -> text = v.filter { it.isDigit() }.take(4) } },
            confirmButton = { TextButton({ text.toIntOrNull()?.let(onChange); edit = false }) { Text("OK") } },
            dismissButton = { TextButton({ edit = false }) { Text("Anuluj") } },
        )
    }
}

@Composable
fun ProductsScreen(state: AppState, onLogin: () -> Unit) {
    val focus = LocalFocusManager.current
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        OutlinedTextField(
            value = state.query,
            onValueChange = { state.query = it },
            placeholder = { Text("Kod albo nazwa produktu") },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = { if (state.query.isNotEmpty() || state.heading != null) IconButton({ state.home() }) { Icon(Icons.Default.Clear, "Wyczyść") } },
            singleLine = true,
            shape = CircleShape,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus(); state.search() }),
            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        )
        val heading = state.heading
        // Nowe wyniki zaczynają się od góry, a powrót ze szczegółów nie przewija listy.
        key(heading) { LazyVerticalGrid(
            GridCells.Fixed(if (heading != null && state.gallery) 2 else 1),
            Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 16.dp),
        ) {
            if (state.user == null) wide("login") {
                Panel(Modifier.clickable(onClick = onLogin)) {
                    Text("Zaloguj się, żeby widzieć swoje ceny hurtowe", style = MaterialTheme.typography.titleSmall)
                    Text("Bez logowania sklep pokazuje ceny publiczne.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (heading == null) {
                wide("cat") { Text("Kategorie", style = MaterialTheme.typography.titleMedium) }
                items(MAIN_CATEGORIES, key = { it.url }) { c ->
                    Card(
                        Modifier.fillMaxWidth().clickable { state.openCategory(c) },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(c.name, Modifier.weight(1f))
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            } else {
                wide("head") {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(heading, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            IconButton({ state.changeGallery(!state.gallery) }) {
                                if (state.gallery) Icon(Icons.AutoMirrored.Filled.ViewList, "Pokaż jako listę")
                                else Icon(Icons.Default.GridView, "Pokaż jako galerię")
                            }
                        }
                        if (state.user != null && state.publicPrices && state.products.isNotEmpty()) Text(
                            "Uwaga: sklep pokazuje ceny publiczne, nie hurtowe.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                if (state.subcategories.isNotEmpty()) wide("sub") {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.subcategories.forEach { c -> AssistChip({ state.openCategory(c) }, { Text(c.name) }) }
                    }
                }
                items(state.products, key = { it.path }) { if (state.gallery) ProductTile(state, it) else ProductRow(state, it) }
                wide("end") {
                    val error = state.error
                    when {
                        state.loading -> Box(Modifier.fillMaxWidth().padding(20.dp), Alignment.Center) { CircularProgressIndicator() }
                        error != null -> Column {
                            Text(error, color = MaterialTheme.colorScheme.error)
                            if (state.products.isEmpty() && state.query.isNotBlank()) TextButton({ state.search() }) { Text("Spróbuj ponownie") }
                            else if (state.next != null) TextButton({ state.loadMore() }) { Text("Spróbuj ponownie") }
                        }
                        state.next != null -> LaunchedEffect(state.next) { state.loadMore() }
                        state.products.isEmpty() -> Text("Nic nie znaleziono.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        } }
    }
}

/** Element na całą szerokość, także w galerii. */
private fun LazyGridScope.wide(key: String, content: @Composable LazyGridItemScope.() -> Unit) =
    item(key = key, span = { GridItemSpan(maxLineSpan) }, content = content)

fun shortName(p: Product) = p.name.removePrefix(p.code).trimStart(' ', '-', '–')

@Composable
private fun ProductTile(state: AppState, p: Product) = Card(
    Modifier.fillMaxWidth().clickable { state.openDetail(p) },
    shape = MaterialTheme.shapes.medium,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
) {
    // Stała liczba linii, żeby kafelki w rzędzie były równe.
    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Photo(p.image, Modifier.fillMaxWidth().aspectRatio(1f))
        Text(p.code, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.tertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            shortName(p), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        val net = p.net
        Text(net?.let(::money) ?: "Brak ceny", style = MaterialTheme.typography.titleMedium, maxLines = 1)
        Text(
            if (net == null) "" else "netto, ${money(p.gross ?: percent(net, 123))} brutto", style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Box(Modifier.fillMaxWidth().height(48.dp), Alignment.Center) {
            val n = state.qty(p.path)
            if (n > 0) Stepper(n) { state.setQty(p, it) }
            else if (net != null) Button({ state.setQty(p, 1) }, Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Do koszyka", maxLines = 1) }
        }
    }
}

@Composable
private fun ProductRow(state: AppState, p: Product) = Panel(Modifier.clickable { state.openDetail(p) }) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Photo(p.image)
        Column(Modifier.weight(1f)) {
            Text(p.code, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.tertiary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                shortName(p), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
            p.stock?.let { Text("Dostępność: $it", style = MaterialTheme.typography.bodySmall) }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        val net = p.net
        if (net == null) Text("Brak ceny w sklepie", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        else {
            Column(Modifier.weight(1f)) {
                Text(money(net) + " netto", style = MaterialTheme.typography.titleMedium)
                p.gross?.let { Text(money(it) + " brutto", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            val n = state.qty(p.path)
            if (n > 0) Stepper(n) { state.setQty(p, it) }
            else Button({ state.setQty(p, 1) }) { Text("Do koszyka") }
        }
    }
}

@Composable
fun CartScreen(state: AppState, onShop: () -> Unit) {
    var clear by remember { mutableStateOf(false) }
    val both = state.user != null && state.autoSync
    var own by remember { mutableStateOf(false) }
    var pdf by remember { mutableStateOf(false) }
    var send by remember { mutableStateOf(false) }
    if (state.cart.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(24.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            Icon(Icons.Default.ShoppingCart, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Koszyk jest pusty", Modifier.padding(12.dp), style = MaterialTheme.typography.titleMedium)
            Button(onShop) { Text("Szukaj produktów") }
        }
        return
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Koszyk", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            if (state.refreshing) CircularProgressIndicator(Modifier.padding(12.dp).size(22.dp))
            else IconButton({ state.refreshPrices() }) { Icon(Icons.Default.Refresh, "Odśwież ceny") }
            IconButton({ clear = true }) { Icon(Icons.Default.Delete, "Wyczyść koszyk") }
        }
        SyncStatus(state)
        LazyColumn(
            Modifier.weight(1f).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(vertical = 8.dp),
        ) {
            items(state.cart, key = { it.key }) { i ->
                Panel(if (i.own) Modifier else Modifier.clickable { state.openDetail(i) }) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (!i.own) Photo(i.image)
                        Column(Modifier.weight(1f)) {
                            Text(i.code.ifBlank { i.name }, style = MaterialTheme.typography.titleSmall)
                            Text(
                                if (i.own) "Własna pozycja, tylko w ofercie" else i.name.removePrefix(i.code).trimStart(' ', '-', '–'),
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(money(i.net * i.qty) + " netto", style = MaterialTheme.typography.titleMedium)
                            Text(money(i.net) + " za szt.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Stepper(i.qty) { n -> state.setQty(i.key, n) }
                    }
                }
            }
            item(key = "own") { OutlinedButton({ own = true }, Modifier.fillMaxWidth()) { Text("Dodaj własną pozycję, np. montaż") } }
        }
        Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 6.dp) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                val net = shopNet(state.cart)
                Column(Modifier.weight(1f)) {
                    Text(money(net) + " netto", style = MaterialTheme.typography.titleLarge)
                    Text(money(percent(net, 123)) + " brutto", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                OutlinedButton({ send = true }, enabled = state.cart.any { !it.own }) { Text("Do sklepu") }
                Spacer(Modifier.width(8.dp))
                Button({ pdf = true }) { Text("PDF") }
            }
        }
    }
    if (clear) AlertDialog(
        onDismissRequest = { clear = false },
        title = { Text("Wyczyścić koszyk?") },
        text = { Text("Usunie wszystkie pozycje (${state.cart.size}) z telefonu." + if (both) " Możesz też usunąć te same produkty z koszyka w sklepie. Inne, które tam leżą, zostaną." else "") },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                TextButton({ state.clearCart(false); clear = false }) { Text(if (both) "Tylko w telefonie" else "Wyczyść") }
                if (both) TextButton({ state.clearCart(true); clear = false }) { Text("W telefonie i w sklepie") }
                TextButton({ clear = false }) { Text("Anuluj") }
            }
        },
    )
    if (own) OwnDialog({ own = false }) { n, v, q -> state.addOwn(n, v, q) }
    if (pdf) PdfSheetDialog(state) { pdf = false }
    if (send) SendDialog(state) { send = false }
}

/** Jedna linijka o tym, czy koszyk na stronie jest taki sam jak w telefonie. */
@Composable
private fun SyncStatus(state: AppState) {
    val error = state.syncError
    val (text, bad) = when {
        !state.autoSync -> "Automatyczne wysyłanie do sklepu jest wyłączone" to false
        state.user == null -> "Zaloguj się w Ustawieniach, żeby koszyk trafiał na stronę" to true
        state.syncing -> "Wysyłam do koszyka w sklepie…" to false
        error != null -> error to true
        state.waiting -> "Czeka na wysłanie do sklepu" to false
        else -> return
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
            color = if (bad) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (state.autoSync && state.user != null && !state.syncing && state.waiting) TextButton({ state.syncSoon(0) }) { Text("Ponów") }
    }
}

/** Wysyłka koszyka na konto w sklepie: najpierw pokazuje, co już tam jest, potem dopiero dodaje. */
@Composable
private fun SendDialog(state: AppState, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var there by remember { mutableStateOf<List<ShopLine>?>(null) }
    var result by remember { mutableStateOf<SendResult?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        state.shopBasket { r -> r.onSuccess { there = it }.onFailure { error = state.describe(it) } }
    }
    val lines = there
    val done = result
    val problem = error
    AlertDialog(
        onDismissRequest = { if (!sending) onClose() },
        title = { Text(if (done != null) "Koszyk w sklepie" else "Wysłać do koszyka w sklepie?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    problem != null -> Text(problem, color = MaterialTheme.colorScheme.error)
                    done != null -> {
                        Text(if (done.problems.isEmpty()) "Ilości w sklepie się zgadzają." else "Sprawdź w sklepie:")
                        done.problems.forEach { Text(it, color = MaterialTheme.colorScheme.error) }
                        Text("Dostawę, płatność i zamówienie kończysz na stronie, po zalogowaniu na to samo konto.")
                    }
                    lines == null || sending -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(22.dp))
                        Text(if (sending) "Wysyłam…" else "Sprawdzam koszyk w sklepie…", Modifier.padding(start = 12.dp))
                    }
                    else -> {
                        Text("Produktów do wysłania: ${state.cart.count { !it.own }}. Własne pozycje zostają w telefonie.")
                        if (lines.isEmpty()) Text("Koszyk w sklepie jest pusty.")
                        else {
                            Text("W koszyku sklepu już jest:", style = MaterialTheme.typography.titleSmall)
                            lines.forEach { Text("${it.qty ?: "?"} × ${it.name}", style = MaterialTheme.typography.bodyMedium) }
                            Text("Produkty z telefonu ustawię na ilość z telefonu. Pozostałych nie ruszę.")
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (done != null) TextButton({
                runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("$SHOP/basket/index"))) }
                onClose()
            }) { Text("Otwórz w przeglądarce") }
            else if (problem == null) TextButton({
                sending = true
                state.sendCart { r ->
                    sending = false
                    r.onSuccess { result = it }.onFailure { error = state.describe(it) + " Część produktów mogła już trafić do koszyka. Ponowne wysłanie niczego nie zdubluje." }
                }
            }, enabled = lines != null && !sending) { Text("Wyślij") }
        },
        dismissButton = { TextButton(onClose, enabled = !sending) { Text("Zamknij") } },
    )
}

@Composable
private fun OwnDialog(onClose: () -> Unit, onAdd: (String, Long, Int) -> Unit) {
    var name by remember { mutableStateOf("") }
    var price by remember { mutableStateOf("") }
    var qty by remember { mutableStateOf("1") }
    val net = parseMoney(price)
    val n = qty.toIntOrNull() ?: 0
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Własna pozycja") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Field("Nazwa", name) { name = it }
                Field("Cena netto za sztukę", price, keyboard = KeyboardType.Decimal) { price = it }
                Field("Ilość", qty, keyboard = KeyboardType.Number) { v -> qty = v.filter { it.isDigit() }.take(4) }
            }
        },
        confirmButton = {
            TextButton({ onAdd(name.trim(), net ?: 0, n); onClose() }, enabled = name.isNotBlank() && net != null && n > 0) { Text("Dodaj") }
        },
        dismissButton = { TextButton(onClose) { Text("Anuluj") } },
    )
}

@Composable
private fun PdfSheetDialog(state: AppState, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var kind by remember { mutableStateOf(PdfKind.OFERTA) }
    var busy by remember { mutableStateOf(false) }
    val o = state.offer
    var margin by remember { mutableStateOf(o.margin.toString()) }
    var valid by remember { mutableStateOf(o.validDays.toString()) }
    val items = if (kind == PdfKind.OFERTA) state.cart else state.cart.filterNot { it.own }

    fun make(action: (Context, File) -> Unit) {
        busy = true
        scope.launch {
            val r = runCatching {
                withContext(Dispatchers.IO) { Pdf.create(ctx, state.store, kind, state.cart, state.offer, state.company) }.also { action(ctx, it) }
            }
            busy = false
            r.onFailure {
                val text = if (it is android.content.ActivityNotFoundException) "Brak aplikacji do otwierania PDF" else "Nie udało się: ${it.message}"
                Toast.makeText(ctx, text, Toast.LENGTH_LONG).show()
            }
        }
    }

    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PdfKind.entries.forEach { k ->
                Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { kind = k }, verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(kind == k, { kind = k })
                    Column {
                        Text(k.title, style = MaterialTheme.typography.titleSmall)
                        Text(k.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (kind != PdfKind.ZAMOWIENIE) {
                Field("Klient", o.client) { state.updateOffer(state.offer.copy(client = it)) }
                Field("Adres", o.address) { state.updateOffer(state.offer.copy(address = it)) }
            }
            if (kind == PdfKind.OFERTA) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field("Marża %", margin, Modifier.weight(1f), KeyboardType.Number) { v ->
                        margin = v.filter { it.isDigit() }.take(3)
                        state.updateOffer(state.offer.copy(margin = margin.toIntOrNull() ?: 0))
                    }
                    Field("Ważna dni", valid, Modifier.weight(1f), KeyboardType.Number) { v ->
                        valid = v.filter { it.isDigit() }.take(3)
                        state.updateOffer(state.offer.copy(validDays = valid.toIntOrNull() ?: 0))
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("VAT")
                    listOf(8, 23).forEach { v -> FilterChip(o.vat == v, { state.updateOffer(state.offer.copy(vat = v)) }, { Text("$v%") }) }
                }
                Field("Uwagi", o.notes, lines = 2) { state.updateOffer(state.offer.copy(notes = it)) }
                val net = offerNet(state.cart, o.margin)
                Text("Dla klienta: ${money(net)} netto, ${money(net + percent(net, o.vat))} brutto", style = MaterialTheme.typography.titleSmall)
            }
            if (items.isEmpty()) Text("W koszyku nie ma produktów ze sklepu.", color = MaterialTheme.colorScheme.error)
            Button({ make(Pdf::share) }, Modifier.fillMaxWidth(), enabled = !busy && items.isNotEmpty()) { Caption(Icons.Default.Share, "Udostępnij PDF") }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ make(Pdf::open) }, Modifier.weight(1f), enabled = !busy && items.isNotEmpty()) { Caption(Icons.Default.Visibility, "Podgląd") }
                OutlinedButton({ make(Pdf::print) }, Modifier.weight(1f), enabled = !busy && items.isNotEmpty()) { Caption(Icons.Default.Print, "Drukuj") }
            }
        }
    }
}

@Composable
private fun Caption(icon: ImageVector, text: String) = Row(verticalAlignment = Alignment.CenterVertically) {
    Icon(icon, null, Modifier.size(18.dp))
    Spacer(Modifier.width(6.dp))
    Text(text)
}

@Composable
fun SettingsScreen(state: AppState) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
) {
    val ctx = LocalContext.current
    Text("Ustawienia", style = MaterialTheme.typography.titleLarge)
    Panel {
        Text("Konto w sklepie", style = MaterialTheme.typography.titleMedium)
        val user = state.user
        if (user != null) {
            Text(user)
            OutlinedButton({ state.logout() }) { Text("Wyloguj") }
        } else {
            var login by remember { mutableStateOf("") }
            var pass by remember { mutableStateOf("") }
            var busy by remember { mutableStateOf(false) }
            var error by remember { mutableStateOf<String?>(null) }
            Field("E-mail (login)", login, keyboard = KeyboardType.Email) { login = it }
            Field("Hasło", pass, keyboard = KeyboardType.Password, visual = PasswordVisualTransformation()) { pass = it }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button({
                busy = true
                error = null
                state.login(login.trim(), pass) { busy = false; error = it }
            }, enabled = !busy && login.isNotBlank() && pass.isNotEmpty()) { Text(if (busy) "Loguję…" else "Zaloguj") }
            Text("Hasło zostaje zaszyfrowane w tym telefonie i trafia tylko do sklepu.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Koszyk także na stronie", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Dodanie, zmiana ilości i usunięcie od razu trafia do koszyka w sklepie. Wyłącz, gdy robisz samą wycenę.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(state.autoSync, { state.changeAutoSync(it) })
        }
    }
    Panel {
        Text("Dane firmy na PDF", style = MaterialTheme.typography.titleMedium)
        val c = state.company
        Field("Nazwa", c.name) { state.updateCompany(state.company.copy(name = it)) }
        Field("Adres", c.address) { state.updateCompany(state.company.copy(address = it)) }
        Field("NIP", c.nip) { state.updateCompany(state.company.copy(nip = it)) }
        Field("Telefon", c.phone, keyboard = KeyboardType.Phone) { state.updateCompany(state.company.copy(phone = it)) }
        Field("E-mail", c.email, keyboard = KeyboardType.Email) { state.updateCompany(state.company.copy(email = it)) }
        var hasLogo by remember { mutableStateOf(state.store.logoFile.exists()) }
        val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) runCatching {
                ctx.contentResolver.openInputStream(uri)!!.use { i -> state.store.logoFile.outputStream().use { i.copyTo(it) } }
            }.onSuccess { hasLogo = true }.onFailure { Toast.makeText(ctx, "Nie udało się wczytać logo", Toast.LENGTH_LONG).show() }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ pick.launch("image/*") }) { Text(if (hasLogo) "Zmień logo" else "Wybierz logo") }
            if (hasLogo) TextButton({ state.store.logoFile.delete(); hasLogo = false }) { Text("Usuń logo") }
        }
    }
    Panel {
        Text("O aplikacji", style = MaterialTheme.typography.titleMedium)
        UpdateCard()
    }
}
