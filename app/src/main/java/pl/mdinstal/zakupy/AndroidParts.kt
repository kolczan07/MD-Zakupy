package pl.mdinstal.zakupy

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.KeyStore
import java.time.LocalDate
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Dane na telefonie. Hasło do sklepu jest szyfrowane kluczem z Android Keystore. */
class Store(private val ctx: Context) {
    private val prefs = ctx.getSharedPreferences("zakupy", Context.MODE_PRIVATE)

    val logoFile = File(ctx.filesDir, "logo")

    fun loadCart(): List<Item> = runCatching {
        val a = JSONArray(prefs.getString("cart", "[]"))
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Item(
                o.getString("key"), o.getString("name"), if (o.optBoolean("own")) "" else cleanCode(o.getString("code"), o.getString("name")), o.optString("image").ifEmpty { null },
                o.getLong("net"), o.getInt("qty"), o.optBoolean("own"),
                o.optLong("id").takeIf { it > 0 },
            )
        }
    }.getOrDefault(emptyList())

    fun saveCart(items: List<Item>) {
        val a = JSONArray()
        items.forEach {
            a.put(
                JSONObject().put("key", it.key).put("name", it.name).put("code", it.code).put("image", it.image.orEmpty())
                    .put("net", it.net).put("qty", it.qty).put("own", it.own).put("id", it.id ?: 0L),
            )
        }
        prefs.edit().putString("cart", a.toString()).apply()
    }

    /** Zmiany koszyka, które jeszcze nie dotarły do sklepu (przeżywają brak sieci i zamknięcie aplikacji). */
    fun loadPending(): List<Wanted> = runCatching {
        val a = JSONArray(prefs.getString("pending", "[]"))
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Wanted(o.getString("key"), o.getString("code"), o.optLong("id").takeIf { it > 0 }, 0)
        }
    }.getOrDefault(emptyList())

    fun savePending(items: Collection<Wanted>) {
        val a = JSONArray()
        items.forEach { a.put(JSONObject().put("key", it.key).put("code", it.code).put("id", it.id ?: 0L)) }
        prefs.edit().putString("pending", a.toString()).apply()
    }

    var autoSync: Boolean
        get() = prefs.getBoolean("autoSync", true)
        set(v) = prefs.edit().putBoolean("autoSync", v).apply()

    /** Produkty jako kafelki ze zdjęciami (true) albo lista. */
    var gallery: Boolean
        get() = prefs.getBoolean("gallery", true)
        set(v) = prefs.edit().putBoolean("gallery", v).apply()

    fun loadOffer() = Offer(
        prefs.getString("client", "").orEmpty(), prefs.getString("clientAddress", "").orEmpty(),
        prefs.getInt("margin", 20), prefs.getInt("vat", 23), prefs.getInt("valid", 14), prefs.getString("notes", "").orEmpty(),
    )

    fun saveOffer(o: Offer) = prefs.edit().putString("client", o.client).putString("clientAddress", o.address)
        .putInt("margin", o.margin).putInt("vat", o.vat).putInt("valid", o.validDays).putString("notes", o.notes).apply()

    fun loadCompany(): Company {
        val d = Company()
        return Company(
            prefs.getString("coName", null) ?: d.name, prefs.getString("coAddress", "").orEmpty(),
            prefs.getString("coNip", "").orEmpty(), prefs.getString("coPhone", "").orEmpty(), prefs.getString("coEmail", "").orEmpty(),
        )
    }

    fun saveCompany(c: Company) = prefs.edit().putString("coName", c.name).putString("coAddress", c.address)
        .putString("coNip", c.nip).putString("coPhone", c.phone).putString("coEmail", c.email).apply()

    fun credentials(): Pair<String, String>? {
        val user = prefs.getString("user", null) ?: return null
        val pass = prefs.getString("pass", null)?.let { runCatching { decrypt(it) }.getOrNull() } ?: return null
        return user to pass
    }

    fun saveCredentials(user: String, pass: String) = prefs.edit().putString("user", user).putString("pass", encrypt(pass)).apply()

    fun clearCredentials() = prefs.edit().remove("user").remove("pass").apply()

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey("sklep", null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder("sklep", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build(),
        )
        return gen.generateKey()
    }

    private fun encrypt(s: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        return Base64.encodeToString(c.iv + c.doFinal(s.toByteArray()), Base64.NO_WRAP)
    }

    private fun decrypt(s: String): String {
        val b = Base64.decode(s, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 0, 12))
        return String(c.doFinal(b, 12, b.size - 12))
    }
}

private class PdfSheet(private val doc: PdfDocument, logoFile: File) : Sheet {
    private val logo = if (logoFile.exists()) BitmapFactory.decodeFile(logoFile.path) else null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val bold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    private var page: PdfDocument.Page? = null
    private var number = 0
    private val canvas: Canvas get() = page!!.canvas

    override fun newPage() {
        finish()
        page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, ++number).create())
    }

    fun finish() {
        page?.let(doc::finishPage)
        page = null
    }

    private fun font(size: Float, b: Boolean) = paint.apply {
        style = Paint.Style.FILL
        textSize = size
        typeface = if (b) bold else Typeface.SANS_SERIF
    }

    override fun width(s: String, size: Float, bold: Boolean) = font(size, bold).measureText(s)

    override fun text(s: String, x: Float, y: Float, size: Float, bold: Boolean, color: Int) {
        canvas.drawText(s, x, y, font(size, bold).also { it.color = color })
    }

    override fun fill(x: Float, y: Float, w: Float, h: Float, color: Int) {
        paint.style = Paint.Style.FILL
        paint.color = color
        canvas.drawRect(x, y, x + w, y + h, paint)
    }

    override fun box(x: Float, y: Float, s: Float, color: Int) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f
        paint.color = color
        canvas.drawRect(x, y, x + s, y + s, paint)
    }

    override fun logo(x: Float, y: Float, h: Float): Boolean {
        val b = logo ?: return false
        val k = minOf(h / b.height, 220f / b.width)
        canvas.drawBitmap(b, null, RectF(x, y, x + b.width * k, y + b.height * k), paint)
        return true
    }
}

object Pdf {
    fun create(ctx: Context, store: Store, kind: PdfKind, items: List<Item>, offer: Offer, company: Company): File {
        val dir = File(ctx.cacheDir, "pdf").apply { mkdirs() }
        val file = File(dir, "${kind.file} ${LocalDate.now()}.pdf")
        val doc = PdfDocument()
        try {
            val sheet = PdfSheet(doc, store.logoFile)
            DocWriter(sheet, company).write(kind, items, offer, LocalDate.now())
            sheet.finish()
            file.outputStream().use(doc::writeTo)
        } finally {
            doc.close()
        }
        return file
    }

    private fun uri(ctx: Context, f: File) = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)

    fun open(ctx: Context, f: File) = ctx.startActivity(
        Intent(Intent.ACTION_VIEW).setDataAndType(uri(ctx, f), "application/pdf").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
    )

    fun share(ctx: Context, f: File) {
        val u = uri(ctx, f)
        val send = Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, u)
            .putExtra(Intent.EXTRA_SUBJECT, f.nameWithoutExtension).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = android.content.ClipData.newRawUri(f.name, u)
        ctx.startActivity(Intent.createChooser(send, "Udostępnij PDF"))
    }

    /** Systemowe okno druku: drukarka albo "Zapisz jako PDF". */
    fun print(ctx: Context, f: File) {
        val pm = ctx.getSystemService(Context.PRINT_SERVICE) as PrintManager
        pm.print(
            f.nameWithoutExtension,
            object : PrintDocumentAdapter() {
                override fun onLayout(old: PrintAttributes?, new: PrintAttributes?, cancel: CancellationSignal?, callback: LayoutResultCallback, extras: Bundle?) {
                    if (cancel?.isCanceled == true) return callback.onLayoutCancelled()
                    callback.onLayoutFinished(
                        PrintDocumentInfo.Builder(f.name).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(), old != new,
                    )
                }

                override fun onWrite(pages: Array<out PageRange>?, dest: ParcelFileDescriptor, cancel: CancellationSignal?, callback: WriteResultCallback) {
                    try {
                        f.inputStream().use { i -> FileOutputStream(dest.fileDescriptor).use { o -> i.copyTo(o) } }
                        callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                    } catch (e: Exception) {
                        callback.onWriteFailed(e.message)
                    }
                }
            },
            PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build(),
        )
    }
}
