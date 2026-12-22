@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package pl.mdinstal.zakupy

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Stan aplikacji wspólny dla ekranów. */
class AppState(ctx: Context, private val scope: CoroutineScope) {
    val store = Store(ctx.applicationContext)
    val shop = Shop { store.credentials() }

    var cart by mutableStateOf(store.loadCart())
        private set
    var offer by mutableStateOf(store.loadOffer())
        private set
    var company by mutableStateOf(store.loadCompany())
        private set
    var user by mutableStateOf(store.credentials()?.first)
        private set

    var query by mutableStateOf("")
    var heading by mutableStateOf<String?>(null)
        private set
    var products by mutableStateOf<List<Product>>(emptyList())
        private set
    var subcategories by mutableStateOf<List<Category>>(emptyList())
        private set
    var next by mutableStateOf<String?>(null)
        private set
    var publicPrices by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var message by mutableStateOf<String?>(null)
    var refreshing by mutableStateOf(false)
        private set

    private var job: Job? = null

    fun search() {
        val q = query.trim()
        if (q.length < 2) return
        load("Wyniki: $q") { shop.search(q) }
    }

    fun openCategory(c: Category) {
        query = ""
        load(c.name) { shop.list(c.url) }
    }

    fun home() {
        job?.cancel()
        loading = false
        heading = null
        products = emptyList()
        subcategories = emptyList()
        next = null
        error = null
        query = ""
    }

    private fun load(title: String, fetch: () -> ListPage) {
        job?.cancel()
        heading = title
        products = emptyList()
        subcategories = emptyList()
        next = null
        run(fetch) { p ->
            products = p.products
            subcategories = p.subcategories
        }
    }

    fun loadMore() {
        val url = next ?: return
        if (loading) return
        run({ shop.list(url) }) { p ->
            val known = products.map { it.path }.toSet()
            products = products + p.products.filter { it.path !in known }
        }
    }

    private fun run(fetch: () -> ListPage, onPage: (ListPage) -> Unit) {
        loading = true
        error = null
        job = scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching(fetch) }
            loading = false
            r.onSuccess { p ->
                onPage(p)
                next = p.next
                publicPrices = p.wholesaleHidden
            }.onFailure { error = describe(it) }
        }
    }

    fun describe(e: Throwable) = when (e) {
        is Shop.LoginFailed -> "Sklep odrzucił login albo hasło. Popraw je w Ustawieniach."
        is java.net.UnknownHostException -> "Brak połączenia z internetem."
        is java.net.SocketTimeoutException -> "Sklep nie odpowiada. Spróbuj ponownie."
        else -> e.message ?: "Nieznany błąd"
    }

    fun login(user: String, pass: String, onDone: (String?) -> Unit) {
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { shop.login(user, pass) } }
            r.onSuccess {
                store.saveCredentials(user, pass)
                this@AppState.user = user
                home()
            }
            onDone(r.exceptionOrNull()?.let { if (it is Shop.LoginFailed) "Zły login albo hasło." else describe(it) })
        }
    }

    fun logout() {
        store.clearCredentials()
        user = null
        home()
        scope.launch(Dispatchers.IO) { shop.forget() }
    }

    private fun putCart(items: List<Item>) {
        cart = items
        store.saveCart(items)
    }

    fun qty(key: String) = cart.firstOrNull { it.key == key }?.qty ?: 0

    fun setQty(p: Product, n: Int) {
        val net = p.net ?: return
        if (cart.any { it.key == p.path }) setQty(p.path, n)
        else if (n > 0) putCart(cart + Item(p.path, p.name, p.code, p.image, net, n, id = p.id))
    }

    fun setQty(key: String, n: Int) =
        putCart(if (n <= 0) cart.filter { it.key != key } else cart.map { if (it.key == key) it.copy(qty = n.coerceAtMost(9999)) else it })

    fun addOwn(name: String, net: Long, qty: Int) =
        putCart(cart + Item("own:" + System.currentTimeMillis(), name, "", null, net, qty, own = true))

    fun clearCart() = putCart(emptyList())

    fun updateOffer(o: Offer) {
        offer = o
        store.saveOffer(o)
    }

    fun updateCompany(c: Company) {
        company = c
        store.saveCompany(c)
    }

    fun shopBasket(onDone: (Result<List<ShopLine>>) -> Unit) {
        scope.launch { onDone(withContext(Dispatchers.IO) { runCatching { shop.accountBasket() } }) }
    }

    fun sendCart(onDone: (Result<SendResult>) -> Unit) {
        val items = cart
        scope.launch { onDone(withContext(Dispatchers.IO) { runCatching { shop.send(items) } }) }
    }

    /** Sprawdza aktualne ceny pozycji, szukając każdej po kodzie. */
    fun refreshPrices() {
        if (refreshing) return
        refreshing = true
        scope.launch {
            var changed = 0
            var missing = 0
            var failure: Throwable? = null
            for (item in cart.filterNot { it.own }) {
                val r = withContext(Dispatchers.IO) { runCatching { shop.search(item.code) } }
                failure = r.exceptionOrNull()
                if (failure != null) break
                val net = r.getOrNull()?.products?.firstOrNull { it.path == item.key }?.net
                if (net == null) missing++
                else if (net != item.net) {
                    changed++
                    putCart(cart.map { if (it.key == item.key) it.copy(net = net) else it })
                }
            }
            refreshing = false
            message = failure?.let(::describe)
                ?: ("Zmienione ceny: $changed" + if (missing > 0) ". Bez ceny w sklepie: $missing" else "")
        }
    }
}

class MainActivity : ComponentActivity() {
    private val scope = MainScope()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val state = AppState(this, scope)
        setContent { ZakupyTheme(isSystemInDarkTheme()) { App(state) } }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}

@Composable
fun App(state: AppState) {
    val ctx = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    val snack = remember { SnackbarHostState() }
    var update by remember { mutableStateOf<Updater.Info?>(null) }

    LaunchedEffect(Unit) {
        update = withContext(Dispatchers.IO) { runCatching { Updater.latest() }.getOrNull() }?.takeIf { Updater.isNewer(ctx, it) }
    }
    LaunchedEffect(state.message) {
        state.message?.let {
            snack.showSnackbar(it)
            state.message = null
        }
    }
    BackHandler(enabled = tab != 0 || state.heading != null) { if (tab != 0) tab = 0 else state.home() }

    Scaffold(
        snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(tab == 0, { tab = 0 }, { Icon(Icons.Default.Search, null) }, label = { Text("Produkty") })
                NavigationBarItem(
                    tab == 1, { tab = 1 },
                    {
                        BadgedBox(badge = { if (state.cart.isNotEmpty()) Badge { Text("${state.cart.size}") } }) {
                            Icon(Icons.Default.ShoppingCart, null)
                        }
                    },
                    label = { Text("Koszyk") },
                )
                NavigationBarItem(tab == 2, { tab = 2 }, { Icon(Icons.Default.Settings, null) }, label = { Text("Ustawienia") })
            }
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            when (tab) {
                0 -> ProductsScreen(state) { tab = 2 }
                1 -> CartScreen(state) { tab = 0 }
                else -> SettingsScreen(state)
            }
        }
    }
    update?.let { UpdateDialog(it) { update = null } }
}
