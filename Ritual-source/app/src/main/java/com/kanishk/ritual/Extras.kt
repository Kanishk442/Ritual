package com.kanishk.ritual

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AColor
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.mutableStateListOf
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.google.gson.reflect.TypeToken
import java.io.File
import java.security.KeyStore
import java.time.LocalDate
import java.time.ZoneId
import java.util.Properties
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.mail.Flags
import javax.mail.Folder
import javax.mail.Multipart
import javax.mail.Part
import javax.mail.Session
import javax.mail.internet.InternetAddress
import javax.mail.search.FlagTerm

data class ShopItem(val id: String, val text: String, val done: Boolean = false)
data class VaultDoc(val id: String, val name: String, val type: String, val expiry: Long?, val mime: String, val added: Long)

object Shop {
    fun add(text: String) {
        val items = text.split(Regex(",|\\band\\b|\\n|;")).map { it.trim().replaceFirstChar { c -> c.uppercase() } }.filter { it.isNotBlank() }
        mainPost { items.forEach { DB.shop.add(ShopItem(uid(), it)) }; DB.save() }
    }
    fun toggle(id: String) { val i = DB.shop.indexOfFirst { it.id == id }; if (i >= 0) { DB.shop[i] = DB.shop[i].copy(done = !DB.shop[i].done); DB.save() } }
}

object Vault {
    private const val ALIAS = "ritual_vault_key"
    val docs = mutableStateListOf<VaultDoc>()

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        kg.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        return kg.generateKey()
    }
    fun enc(b: ByteArray): ByteArray { val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, key()); return c.iv + c.doFinal(b) }
    fun dec(b: ByteArray): ByteArray { val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b.copyOfRange(0, 12))); return c.doFinal(b, 12, b.size - 12) }
    fun encStr(s: String): String = Base64.encodeToString(enc(s.toByteArray()), Base64.NO_WRAP)
    fun decStr(s: String): String = try { String(dec(Base64.decode(s, Base64.NO_WRAP))) } catch (e: Exception) { "" }

    private fun dir(c: Context) = File(c.filesDir, "vault").apply { mkdirs() }
    private fun meta(): List<VaultDoc> = try {
        val s = decStr(cfg("vaultMeta")); if (s.isBlank()) emptyList() else Store.gson.fromJson<List<VaultDoc>>(s, TypeToken.getParameterized(List::class.java, VaultDoc::class.java).type)
    } catch (e: Exception) { emptyList() }
    fun load() { docs.clear(); docs.addAll(meta()) }
    private fun save() { DB.cfg["vaultMeta"] = encStr(Store.gson.toJson(docs.toList())); DB.saveCfg() }

    fun add(c: Context, uri: Uri, name: String, type: String, expiry: Long?): Boolean = try {
        val bytes = c.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return false
        if (bytes.size > 25_000_000) return false
        val id = uid()
        File(dir(c), "$id.enc").writeBytes(enc(bytes))
        val d = VaultDoc(id, name, type, expiry, c.contentResolver.getType(uri) ?: "image/jpeg", System.currentTimeMillis())
        mainPost { docs.add(d); save() }; true
    } catch (e: Exception) { false }

    fun delete(c: Context, d: VaultDoc) { File(dir(c), d.id + ".enc").delete(); docs.removeAll { it.id == d.id }; save() }

    fun render(c: Context, d: VaultDoc): List<Bitmap> {
        val bytes = dec(File(dir(c), d.id + ".enc").readBytes())
        if (!d.mime.contains("pdf")) return listOfNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
        val tmp = File(c.cacheDir, "v_" + d.id + ".pdf")
        try {
            tmp.writeBytes(bytes)
            val r = PdfRenderer(ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY)); val out = mutableListOf<Bitmap>()
            for (i in 0 until minOf(r.pageCount, 4)) {
                val p = r.openPage(i); val w = 1080; val h = (p.height * (w / p.width.toFloat())).toInt()
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); bmp.eraseColor(AColor.WHITE)
                p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY); p.close(); out += bmp
            }
            r.close(); return out
        } finally { tmp.delete() }
    }

    suspend fun guessExpiry(c: Context, uri: Uri): Long? {
        val mime = c.contentResolver.getType(uri) ?: ""
        if (!mime.startsWith("image/")) return null
        val t = ocr(c, uri)
        val now = LocalDate.now()
        val dates = Regex("(\\d{1,2})[/.\\-](\\d{1,2})[/.\\-](\\d{4})").findAll(t).mapNotNull { m -> runCatching { LocalDate.of(m.groupValues[3].toInt(), m.groupValues[2].toInt(), m.groupValues[1].toInt()) }.getOrNull() }
            .filter { it.isAfter(now) }.toList()
        return dates.maxOrNull()?.atStartOfDay(ZoneId.systemDefault())?.toInstant()?.toEpochMilli()
    }

    fun expiring(): Int { val now = System.currentTimeMillis(); return meta().count { it.expiry != null && it.expiry < now + 30 * 86400_000L } }

    fun auth(a: FragmentActivity, onOk: () -> Unit, onErr: (String) -> Unit) {
        val p = BiometricPrompt(a, ContextCompat.getMainExecutor(a), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) { onOk() }
            override fun onAuthenticationError(code: Int, msg: CharSequence) { onErr(msg.toString()) }
        })
        p.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle("Unlock vault").setSubtitle("Fingerprint or screen lock")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL).build())
    }
}

object Mail {
    data class M(val from: String, val subject: String, val preview: String)

    private fun body(p: Part): String = try {
        when {
            p.isMimeType("text/plain") -> p.content.toString()
            p.isMimeType("text/html") -> android.text.Html.fromHtml(p.content.toString(), 0).toString()
            p.isMimeType("multipart/*") -> { val mp = p.content as Multipart; (0 until mp.count).joinToString(" ") { body(mp.getBodyPart(it)) } }
            else -> ""
        }
    } catch (e: Exception) { "" }

    fun fetch(user: String, pass: String): List<M> {
        val props = Properties().apply { put("mail.imaps.connectiontimeout", "10000"); put("mail.imaps.timeout", "20000") }
        val st = Session.getInstance(props).getStore("imaps")
        st.connect("imap.gmail.com", 993, user, pass)
        try {
            val f = st.getFolder("INBOX"); f.open(Folder.READ_ONLY)
            val unread = f.search(FlagTerm(Flags(Flags.Flag.SEEN), false)).takeLast(12)
            val out = unread.map { m ->
                val a = m.from?.firstOrNull() as? InternetAddress
                M(a?.personal ?: a?.address ?: "?", m.subject ?: "", body(m).replace(Regex("\\s+"), " ").take(250))
            }.reversed()
            f.close(false); return out
        } finally { try { st.close() } catch (e: Exception) {} }
    }

    fun digest(c: Context): String? {
        val u = cfg("mailUser").trim(); val pw = Vault.decStr(cfg("mailPw"))
        if (u.isBlank() || pw.isBlank()) return "Add your Gmail address and app password in Me first."
        val list = fetch(u, pw)
        if (list.isEmpty()) return "No unread emails."
        val txt = list.joinToString("\n") { "From: ${it.from} | Subject: ${it.subject} | ${it.preview.take(180)}" }
        return Ai.llm(null, "You are an email triage assistant for a final-year engineering student. From these unread emails, write a short digest of only the important items (placements, college, bank, bills, people, deadlines). Ignore promotions and newsletters. Maximum 6 lines in the form 'Sender: gist (action if any)'. If nothing is important, say so in one line.\n\n$txt", 350)
            ?: list.take(6).joinToString("\n") { "${it.from}: ${it.subject}" }
    }
}
