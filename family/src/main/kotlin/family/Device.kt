/*
 * Copyright (c) 2025 Vitor Pamplona
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy of
 * this software and associated documentation files (the "Software"), to deal in
 * the Software without restriction, including without limitation the rights to use,
 * copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the
 * Software, and to permit persons to whom the Software is furnished to do so,
 * subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS
 * FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
 * COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN
 * AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
 * WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */
package family

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.vitorpamplona.amethyst.ui.tor.ArtiNative
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import java.io.ByteArrayOutputStream
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal class Device(
    context: Context,
) : Vault {
    private val prefs = context.getSharedPreferences("private-circle", Context.MODE_PRIVATE)
    private val wrappingKey: SecretKey by lazy {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val alias = "family-v1"
        store.getKey(alias, null) as? SecretKey ?: run {
            check(prefs.all.isEmpty())
            val generator = KeyGenerator.getInstance("AES", "AndroidKeyStore")
            generator.init(
                KeyGenParameterSpec
                    .Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
            generator.generateKey()
        }
    }

    private fun save(
        name: String,
        bytes: ByteArray,
    ) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, wrappingKey)
        cipher.updateAAD(name.toByteArray())
        check(cipher.iv.size == 12)
        val encoded = Base64.getEncoder().encodeToString(cipher.iv + cipher.doFinal(bytes))
        check(prefs.edit().putString(name, encoded).commit())
    }

    override fun read(name: String): ByteArray? {
        val data = Base64.getDecoder().decode(prefs.getString(name, null) ?: return null)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, wrappingKey, GCMParameterSpec(128, data, 0, 12))
        cipher.updateAAD(name.toByteArray())
        return cipher.doFinal(data, 12, data.size - 12)
    }

    override fun write(
        name: String,
        bytes: ByteArray?,
    ) {
        if (bytes == null) check(prefs.edit().remove(name).commit()) else save(name, bytes)
    }

    fun identity(): NostrSignerInternal {
        val bytes = read("identity")
        if (bytes != null) return NostrSignerInternal(KeyPair(privKey = bytes))
        check(!prefs.contains("circle") && !prefs.contains("marmot-circle"))
        val pair = KeyPair()
        save("identity", checkNotNull(pair.privKey))
        return NostrSignerInternal(pair)
    }

    fun save(circle: Circle) = save("marmot-circle", circle.invite.toJson().toByteArray())

    suspend fun circle(me: NostrSignerInternal): Circle? {
        val json = read("marmot-circle")?.decodeToString() ?: return null
        return Circle.accept(json, Event.fromJson(json).pubKey, me, null, this, restore = true)
    }
}

internal object EmbeddedTor {
    private var ready = false
    private var port = 0

    @Synchronized
    fun start(context: Context): Int {
        if (port != 0) return port
        if (!ready) {
            check(ArtiNative.initialize(context.getDir("arti", Context.MODE_PRIVATE).absolutePath) == 0)
            ready = true
        }
        val random = SecureRandom()
        repeat(8) {
            val candidate = 49152 + random.nextInt(16384)
            if (ArtiNative.startSocksProxy(candidate) == 0) {
                port = candidate
                return port
            }
        }
        error("Tor unavailable")
    }
}

internal fun smallPhoto(
    context: Context,
    uri: Uri,
): ByteArray {
    require(uri.scheme == "content")
    val source = ImageDecoder.createSource(context.contentResolver, uri)
    val bitmap =
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val size = info.size
            require(size.width.toLong() * size.height <= 60000000)
            val scale = minOf(1.0, 480.0 / maxOf(size.width, size.height))
            decoder.setTargetSize(maxOf(1, (size.width * scale).toInt()), maxOf(1, (size.height * scale).toInt()))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    try {
        for (quality in listOf(80, 60, 40, 20, 10)) {
            val out = ByteArrayOutputStream()
            check(bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out))
            if (out.size() in 1..30000) return out.toByteArray()
        }
        error("Photo too large")
    } finally {
        bitmap.recycle()
    }
}

internal fun thumbnail(data: ByteArray): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
    if (bounds.outMimeType != "image/jpeg" || bounds.outWidth !in 1..480 || bounds.outHeight !in 1..480) return null
    return BitmapFactory.decodeByteArray(data, 0, data.size)
}
