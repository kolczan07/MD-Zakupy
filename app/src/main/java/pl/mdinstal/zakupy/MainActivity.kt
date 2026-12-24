@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package pl.mdinstal.zakupy

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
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
import androidx.core.view.WindowCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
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

    var autoSync by mutableStateOf(store.autoSync)
        private set
    var syncing by mutableStateOf(false)
        private set
    var syncError by mutableStateOf<String?>(null)
        private set
    /** Są zmiany, które nie dotarły jeszcze do sklepu. */
    var waiting by mutableStateOf(false)
        private set
    private val pending = LinkedHashMap<String, Wanted>().apply { store.loadPending().forEach { put(it.key, it) } }
    private var syncJob: Job? = null

    private var job: Job? = null

    var gallery by mutableStateOf(store.gallery)
        private set

    /** Produkt otwarty na stronie ze szczegółami. */
    var detail by mutableStateOf<Product?>(null)
        private set
    var info by mutableStateOf<ProductInfo?>(null)
        private set
    var infoError by mutableStateOf<String?>(null)
        private set
    private var detailJob: Job? = null

    init {
        syncSoon(0)
    }

    fun changeGallery(on: Boolean) {
        gallery = on
        store.gallery = on
    }

    fun openDetail(p: Product) {
        detail = p
        loadDetail()
    }

    fun openDetail(i: Item) {
        if (!i.own) openDetail(Product(i.key, i.name, i.code, i.image, i.net, percent(i.net, 123), true, i.id))
    }

    fun loadDetail() {
        val p = detail ?: return
        detailJob?.cancel()
        info = null
        infoError = null
        detailJob = scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { shop.details(p.path) } }
            r.onSuccess { info = it }.onFailure { infoError = describe(it) }
        }
    }

    fun closeDetail() {
        detailJob?.cancel()
        detail = null
        info = null
        infoError = null
    }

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
                syncSoon(0)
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
        else if (n > 0) {
            val item = Item(p.path, p.name, p.code, p.image, net, n, id = p.id)
            putCart(cart + item)
            mark(listOf(item))
        }
    }

    fun setQty(key: String, n: Int) {
        val old = cart.filter { it.key == key }
        putCart(if (n <= 0) cart.filter { it.key != key } else cart.map { if (it.key == key) it.copy(qty = n.coerceAtMost(9999)) else it })
        mark(old)
    }

    fun addOwn(name: String, net: Long, qty: Int) =
        putCart(cart + Item("own:" + System.currentTimeMillis(), name, "", null, net, qty, own = true))

    /** [inShop]: usuń te same produkty także z koszyka w sklepie. */
    fun clearCart(inShop: Boolean) {
        val old = cart
        putCart(emptyList())
        if (inShop) mark(old)
        else {
            pending.clear()
            store.savePending(emptyList())
            waiting = false
            syncError = null
        }
    }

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

    /** Wysyła cały koszyk, także pozycje dodane przy wyłączonym automacie. */
    fun sendCart(onDone: (Result<SendResult>) -> Unit) {
        syncJob?.cancel()
        val sent = cart.filterNot { it.own }.map(::wanted)
        val rest = pending.values.filter { p -> sent.none { it.key == p.key } }.map(::current)
        syncing = true
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { shop.sync(sent + rest) } }
            syncing = false
            r.onSuccess {
                settle(sent + rest)
                syncSoon()
            }
            onDone(r)
        }
    }

    private fun wanted(i: Item) = Wanted(i.key, i.code, i.id, i.qty)

    private fun current(w: Wanted) = cart.firstOrNull { it.key == w.key }.let { w.copy(qty = it?.qty ?: 0, code = it?.code ?: cleanCode(w.code, "Produkt")) }

    private fun mark(items: List<Item>) {
        if (!autoSync) return
        items.filterNot { it.own }.forEach { pending[it.key] = wanted(it) }
        store.savePending(pending.values)
        syncSoon()
    }

    /** Zdejmuje z kolejki to, co wysłano, o ile ilość w telefonie nie zmieniła się w trakcie. */
    private fun settle(sent: List<Wanted>) {
        sent.forEach { if (qty(it.key) == it.qty) pending.remove(it.key) }
        store.savePending(pending.values)
        waiting = pending.isNotEmpty()
        syncError = null
    }

    /** Czeka chwilę, żeby kilka kliknięć "+" poszło do sklepu jednym zapytaniem. */
    fun syncSoon(delayMs: Long = 900) {
        waiting = pending.isNotEmpty()
        if (pending.isEmpty() || user == null || syncing) return
        syncJob?.cancel()
        syncJob = scope.launch {
            delay(delayMs)
            syncing = true
            // Od tego miejsca nie przerywamy, bo zapytania i tak dotarłyby do sklepu.
            withContext(NonCancellable) {
                val batch = pending.values.map(::current)
                val r = withContext(Dispatchers.IO) { runCatching { shop.sync(batch) } }
                syncing = false
                r.onSuccess {
                    settle(batch)
                    if (it.problems.isNotEmpty()) {
                        syncError = it.problems.joinToString("\n")
                        message = "Koszyk w sklepie: " + it.problems.first().substringBefore('\n')
                    }
                }.onFailure {
                    syncError = describe(it)
                    message = "Nie wysłano do sklepu: " + describe(it).substringBefore('\n')
                }
                waiting = pending.isNotEmpty()
                if (r.isSuccess && pending.isNotEmpty()) again()
            }
        }
    }

    private fun again() {
        scope.launch { syncSoon() }
    }

    fun changeAutoSync(on: Boolean) {
        autoSync = on
        store.autoSync = on
        if (!on) {
            syncJob?.cancel()
            pending.clear()
            store.savePending(emptyList())
            syncError = null
            waiting = false
        }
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
        // Jasne paski systemowe z ciemnymi ikonami, żeby pasowały do białego motywu.
        window.statusBarColor = android.graphics.Color.WHITE
        window.navigationBarColor = android.graphics.Color.WHITE
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
        val state = AppState(this, scope)
        setContent { ZakupyTheme { App(state) } }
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
    fun go(to: Int) {
        state.closeDetail()
        tab = to
    }
    BackHandler(enabled = tab != 0 || state.heading != null || state.detail != null) {
        if (state.detail != null) state.closeDetail() else if (tab != 0) tab = 0 else state.home()
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                NavigationBarItem(tab == 0, { go(0) }, { Icon(Icons.Default.Search, null) }, label = { Text("Produkty") })
                NavigationBarItem(
                    tab == 1, { go(1) },
                    {
                        BadgedBox(badge = { if (state.cart.isNotEmpty()) Badge { Text("${state.cart.size}") } }) {
                            Icon(Icons.Default.ShoppingCart, null)
                        }
                    },
                    label = { Text("Koszyk") },
                )
                NavigationBarItem(tab == 2, { go(2) }, { Icon(Icons.Default.Settings, null) }, label = { Text("Ustawienia") })
            }
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            when (tab) {
                0 -> ProductsScreen(state) { tab = 2 }
                1 -> CartScreen(state) { tab = 0 }
                else -> SettingsScreen(state)
            }
            // Nakładka, a nie osobny ekran: lista pod spodem zostaje w tym samym miejscu.
            state.detail?.let { p -> key(p.path) { DetailScreen(state, p) } }
        }
    }
    update?.let { UpdateDialog(it) { update = null } }
}
