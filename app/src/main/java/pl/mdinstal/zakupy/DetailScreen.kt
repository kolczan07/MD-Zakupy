@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package pl.mdinstal.zakupy

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage

private fun openUrl(ctx: Context, url: String) {
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        .onFailure { Toast.makeText(ctx, "Brak aplikacji do otwarcia tej strony", Toast.LENGTH_LONG).show() }
}

/** Strona produktu: zdjęcia, cena, opis, specyfikacja i pliki. */
@Composable
fun DetailScreen(state: AppState, p: Product) = Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
    val ctx = LocalContext.current
    val info = state.info
    val error = state.infoError
    var picked by remember { mutableStateOf<String?>(null) }
    val tabs = if (info == null) emptyList() else listOfNotNull(
        "Opis".takeIf { info.description.isNotEmpty() },
        "Specyfikacja".takeIf { info.spec.isNotEmpty() },
        "Pliki".takeIf { info.files.isNotEmpty() },
    )
    val tab = picked ?: tabs.firstOrNull()

    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton({ state.closeDetail() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Wróć") }
            Text(p.code, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            IconButton({ openUrl(ctx, SHOP + p.path) }) { Icon(Icons.AutoMirrored.Filled.OpenInNew, "Otwórz w sklepie") }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp)) {
            item(key = "photos") { Photos(info?.images.orEmpty().ifEmpty { listOfNotNull(p.image) }) }
            item(key = "name") { Text(p.name, Modifier.padding(16.dp), style = MaterialTheme.typography.titleLarge) }
            val stock = info?.stock ?: p.stock
            val notes = listOfNotNull(
                stock?.let { "Dostępność: $it" }, info?.notice,
                "Ma opcje do wyboru. Do koszyka w sklepie dodaj go na stronie (ikona u góry).".takeIf { p.options },
            )
            items(notes) { Text(it, Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp), style = MaterialTheme.typography.titleSmall) }
            when {
                error != null -> item(key = "error") {
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        Text(error, color = MaterialTheme.colorScheme.error)
                        TextButton({ state.loadDetail() }) { Text("Spróbuj ponownie") }
                    }
                }
                info == null -> item(key = "loading") { Box(Modifier.fillMaxWidth().padding(20.dp), Alignment.Center) { CircularProgressIndicator() } }
                else -> {
                    items(info.features) { (name, value) -> Pair2(name, value) }
                    if (tabs.isNotEmpty()) item(key = "tabs") {
                        TabRow(tabs.indexOf(tab).coerceAtLeast(0), Modifier.padding(top = 12.dp, bottom = 8.dp), containerColor = MaterialTheme.colorScheme.surface) {
                            tabs.forEach { t -> Tab(t == tab, { picked = t }, text = { Text(t, maxLines = 1) }) }
                        }
                    } else if (info.features.isEmpty()) item(key = "none") {
                        Text("Sklep nie podał opisu tego produktu.", Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    when (tab) {
                        "Opis" -> items(info.description) { DescText(it) }
                        "Specyfikacja" -> items(info.spec) { r ->
                            if (r.value != null) Pair2(r.name, r.value)
                            else Text(
                                r.name, Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 16.dp, vertical = 8.dp),
                                style = MaterialTheme.typography.titleSmall,
                            )
                        }
                        "Pliki" -> items(info.files) { f ->
                            Row(
                                Modifier.fillMaxWidth().clickable { openUrl(ctx, f.url) }.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Default.Description, null, tint = MaterialTheme.colorScheme.tertiary)
                                Text(f.name, Modifier.padding(start = 12.dp), color = MaterialTheme.colorScheme.tertiary)
                            }
                        }
                    }
                }
            }
        }
        BuyBar(state, p)
    }
}

@Composable
private fun Photos(urls: List<String>) {
    // W trakcie ładowania strony jest jedno zdjęcie z listy, potem cała galeria.
    val pager = rememberPagerState { urls.size.coerceAtLeast(1) }
    Box(Modifier.fillMaxWidth().aspectRatio(1.2f).background(Color.White)) {
        HorizontalPager(pager, Modifier.fillMaxSize()) { i ->
            Box(Modifier.fillMaxSize(), Alignment.Center) {
                val url = urls.getOrNull(i)
                if (url == null) Icon(Icons.Default.Videocam, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.outline)
                else AsyncImage(url, "Zdjęcie produktu", Modifier.fillMaxSize().padding(16.dp), contentScale = ContentScale.Fit)
            }
        }
        if (urls.size > 1) Surface(
            Modifier.align(Alignment.BottomEnd).padding(12.dp), shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceVariant,
        ) { Text("${pager.currentPage + 1} / ${urls.size}", Modifier.padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium) }
    }
}

@Composable
private fun Pair2(name: String, value: String) = Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
    Text(name, Modifier.weight(0.42f).padding(end = 12.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value, Modifier.weight(0.58f), style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun DescText(l: DescLine) = Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = if (l.bullet) 3.dp else 6.dp)) {
    if (l.bullet) Text("•", Modifier.padding(end = 8.dp))
    Text(
        l.text, style = if (l.heading) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
        fontWeight = if (l.heading) FontWeight.SemiBold else null,
    )
}

@Composable
private fun BuyBar(state: AppState, p: Product) = Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 8.dp) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        val net = p.net
        if (net == null) Text("Brak ceny w sklepie", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        else {
            Column(Modifier.weight(1f)) {
                Text(money(net) + " netto", style = MaterialTheme.typography.titleLarge)
                Text(money(p.gross ?: percent(net, 123)) + " brutto", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val n = state.qty(p.path)
            if (n > 0) Stepper(n) { state.setQty(p, it) }
            else Button({ state.setQty(p, 1) }) { Text("Do koszyka") }
        }
    }
}
