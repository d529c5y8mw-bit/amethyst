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

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import kotlinx.coroutines.runBlocking
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.Executors

class FamilyActivity : Activity() {
    companion object {
        private val worker = Executors.newSingleThreadExecutor()
    }

    private lateinit var root: LinearLayout
    private lateinit var status: TextView
    private lateinit var device: Device
    private lateinit var signer: NostrSignerInternal
    private var circle: Circle? = null
    private var socket: WebSocket? = null
    private var session: Session? = null
    private var photo: ByteArray? = null
    private var reply = ""
    private var sentDraft: Triple<String, ByteArray?, String>? = null
    private lateinit var message: EditText
    private lateinit var attachment: TextView
    private lateinit var feed: LinearLayout
    private lateinit var post: Button

    @Volatile private var generation = 0

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val scroll = ScrollView(this)
        scroll.setBackgroundColor(Color.rgb(248, 246, 253))
        root = column()
        scroll.addView(root)
        scroll.setOnApplyWindowInsetsListener { view, insets ->
            view.setPadding(0, insets.systemWindowInsetTop, 0, insets.systemWindowInsetBottom)
            insets
        }
        setContentView(scroll)
        device = Device(this)
        page("Familienlabor")
        status.text = "Geräteschlüssel wird geöffnet …"
        work {
            val local = device.identity()
            val saved = device.circle(local)
            ui {
                signer = local
                circle = saved
                if (saved == null) settings() else home(saved)
            }
        }
    }

    private fun column() =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (18 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad / 2, pad, pad / 2)
        }

    private fun label(
        value: String,
        parent: LinearLayout = root,
        size: Float = 16f,
    ) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(Color.rgb(59, 39, 93))
        setPadding(0, 16, 0, 16)
        parent.addView(this)
    }

    private fun button(
        value: String,
        parent: LinearLayout = root,
        action: () -> Unit,
    ) = Button(this).apply {
        text = value
        isAllCaps = false
        setOnClickListener { action() }
        parent.addView(this)
    }

    private fun field(
        hintText: String,
        value: String = "",
    ) = EditText(this).apply {
        hint = hintText
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        setText(value)
        root.addView(this)
    }

    private fun page(title: String) {
        generation++
        socket?.cancel()
        socket = null
        session = null
        photo = null
        reply = ""
        sentDraft = null
        root.removeAllViews()
        label("AMETHYST   /   TESTVERSION", size = 13f)
        label(title, size = 26f).setTypeface(null, Typeface.BOLD)
        status = label("Nur Testdaten verwenden. Keine geprüfte Privatverbindung.")
    }

    private inner class Job(
        val version: Int,
    ) {
        fun ui(block: () -> Unit) = runOnUiThread { if (generation == version) block() }
    }

    private fun work(block: suspend Job.() -> Unit) {
        val job = Job(generation)
        worker.execute {
            if (job.version != generation) return@execute
            try {
                runBlocking { job.block() }
            } catch (_: Exception) {
                job.ui { status.text = "Vorgang fehlgeschlagen. Eingaben und Verbindung prüfen." }
            } catch (_: LinkageError) {
                job.ui { status.text = "Die Gerätebibliothek ist nicht verfügbar." }
            }
        }
    }

    private fun settings() {
        page("Familienkreis")
        val current = circle
        if (current != null) button("Zurück") { home(current) }
        label("Mein öffentlicher Testschlüssel · nur direkt mit der Familie austauschen")
        label(signer.pubKey, size = 14f).setTextIsSelectable(true)
        if (current == null || current.invite.pubKey != signer.pubKey) {
            label("Für die Einladung das öffentliche Marmot-Paket direkt an die einladende Person geben. Beide öffentlichen Schlüssel separat vergleichen.")
            val packet = label("", size = 13f)
            packet.setTextIsSelectable(true)
            button("Neues Marmot-Schlüsselpaket erstellen") {
                work {
                    val json = Circle.packageFor(signer, device)
                    ui { packet.text = json }
                }
            }
        }
        if (current == null || current.invite.pubKey == signer.pubKey) {
            label("Kreis verwalten", size = 21f)
            val relay = field("StartOS · ws://…onion", current?.url.orEmpty())
            label("Für jedes Mitglied ein frisches, signiertes Marmot-Paket einfügen. Das Feld pubkey mit dem separat erhaltenen Schlüssel vergleichen.")
            val guests = field("Marmot-Pakete · ein JSON pro Zeile")
            label("Jede neue Liste beginnt einen leeren Verlauf. Alle verbleibenden Mitglieder müssen die neue Einladung übernehmen.")
            button("Liste signieren und übernehmen") {
                val url = relay.text.toString().trim()
                val keys =
                    guests.text
                        .lines()
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                work { install(Circle.create(signer, url, keys, current, device)) }
            }
            if (current != null) {
                label("Einladung · enthält die Adresse und alle öffentlichen Schlüssel. Nur vertraulich weitergeben.")
                label(current.invite.toJson(), size = 13f).setTextIsSelectable(true)
            }
        }
        if (current == null || current.invite.pubKey != signer.pubKey) {
            label("Einladung übernehmen", size = 21f)
            label("Den Schlüssel der einladenden Person unabhängig prüfen. Niemals einen privaten Schlüssel eingeben.")
            val owner = field("Öffentlicher Hex-Schlüssel der einladenden Person", current?.invite?.pubKey.orEmpty())
            owner.isEnabled = current == null
            val invite = field("Signierte Einladung einfügen")
            button("Prüfen und beitreten") {
                val json = invite.text.toString().trim()
                val expected = owner.text.toString().trim()
                work { install(Circle.accept(json, expected, signer, current, device)) }
            }
        }
    }

    private fun Job.install(next: Circle) {
        if (generation != version) return
        device.save(next)
        ui {
            circle = next
            home(next)
        }
    }

    private fun home(active: Circle) {
        page("Unser Kreis · ${active.members.size}")
        button("Kreis und Einladung") { settings() }
        button("Über Tor verbinden") { start(active) }
        message = field("Was möchtest du teilen?")
        attachment = label("")
        button("Lokales Foto wählen") {
            startActivityForResult(
                Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "image/*"
                    putExtra(Intent.EXTRA_LOCAL_ONLY, true)
                },
                12,
            )
        }
        button("Foto und Antwortbezug entfernen") {
            photo = null
            reply = ""
            attachment.text = ""
        }
        post =
            button("Verschlüsselt senden") {
                val connection = socket ?: return@button
                val current = session ?: return@button
                val text = message.text.toString()
                val bytes = photo
                val ref = reply
                if ((text.isBlank() && bytes == null) || text.toByteArray().size > 3000) {
                    status.text = "Text oder Foto erforderlich. Text höchstens 3000 Bytes."
                    return@button
                }
                post.isEnabled = false
                sentDraft = Triple(text, bytes, ref)
                status.text = "Warte auf Relay-Bestätigung …"
                work { current.publish(text, bytes, ref, connection::send) }
            }
        post.isEnabled = false
        feed = column()
        root.addView(feed)
        work {
            val recent = active.entries.values.sortedByDescending { it.time }
            ui { render(recent) }
        }
    }

    private fun start(active: Circle) {
        generation++
        socket?.cancel()
        post.isEnabled = false
        status.text = "Tor wird gestartet …"
        val current = Session(active, signer)
        session = current
        work {
            val port = EmbeddedTor.start(applicationContext)
            ui {
                status.text = "Verbinde mit dem Familienrelay …"
                socket = connect(active, port, listener(current, version))
            }
        }
    }

    private fun listener(
        current: Session,
        connectionVersion: Int,
    ) = object : WebSocketListener() {
        override fun onOpen(
            webSocket: WebSocket,
            response: Response,
        ) {
            if (connectionVersion != generation || !webSocket.send(current.subscription())) {
                webSocket.cancel()
                return
            }
            Job(connectionVersion).ui {
                status.text = "Mit dem Relay verbunden"
                post.isEnabled = true
            }
        }

        override fun onMessage(
            webSocket: WebSocket,
            text: String,
        ) {
            if (generation != connectionVersion || text.length > 96000) return
            work {
                if (generation != connectionVersion) return@work
                val result = current.receive(text, webSocket::send)
                val items = if (result == "feed" || result == "confirmed") current.feed else emptyList()
                ui {
                    if (generation != connectionVersion) return@ui
                    when (result) {
                        "feed" -> {
                            render(items)
                        }

                        "confirmed" -> {
                            render(items)
                            status.text = "Relay hat die Marmot-Nachricht angenommen."
                            val draft = sentDraft
                            if (draft != null && draft.first == message.text.toString() && draft.second === photo && draft.third == reply) {
                                message.text.clear()
                                photo = null
                                reply = ""
                                attachment.text = ""
                            }
                            sentDraft = null
                            post.isEnabled = true
                        }

                        "rejected" -> {
                            status.text = "Marmot-Nachricht abgelehnt. Relay-Rechte prüfen und neu verbinden."
                        }

                        "restricted" -> {
                            post.isEnabled = false
                            status.text = "Zugriff eingeschränkt. Relay-Einstellungen prüfen."
                        }
                    }
                }
            }
        }

        private fun disconnected() =
            Job(connectionVersion).ui {
                post.isEnabled = false
                status.text = "Verbindung beendet. Erneut über Tor verbinden."
            }

        override fun onFailure(
            webSocket: WebSocket,
            t: Throwable,
            response: Response?,
        ) = disconnected()

        override fun onClosing(
            webSocket: WebSocket,
            code: Int,
            reason: String,
        ) {
            webSocket.close(1000, null)
            disconnected()
        }
    }

    private fun render(items: List<Entry>) {
        feed.removeAllViews()
        for (item in items) {
            val author = if (item.author == signer.pubKey) "Ich" else item.author.take(12)
            label("$author · " + DateFormat.getDateTimeInstance().format(Date(item.time * 1000)), feed, 13f)
            if (item.reply.isNotEmpty()) {
                val parent = items.firstOrNull { it.id == item.reply }
                label("↳ " + (parent?.text?.take(48) ?: "Antwort"), feed, 14f)
            }
            label(item.text, feed, 18f)
            item.photo?.let { data ->
                val image = ImageView(this)
                image.adjustViewBounds = true
                image.setOnClickListener { image.setImageBitmap(thumbnail(data)) }
                image.setImageResource(android.R.drawable.ic_menu_gallery)
                image.contentDescription = "Foto anzeigen"
                feed.addView(image)
            }
            button("Antworten oder reagieren", feed) {
                reply = item.id
                attachment.text = "Antwort an $author"
                message.requestFocus()
                (root.parent as ScrollView).smoothScrollTo(0, 0)
            }
        }
    }

    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?,
    ) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 12 || resultCode != RESULT_OK || !::attachment.isInitialized) return
        val uri = data?.data ?: return
        work {
            val jpeg = smallPhoto(applicationContext, uri)
            ui {
                photo = jpeg
                attachment.text = "Foto angehängt · ${jpeg.size / 1024} KB"
            }
        }
    }

    override fun onDestroy() {
        generation++
        socket?.cancel()
        super.onDestroy()
    }
}
