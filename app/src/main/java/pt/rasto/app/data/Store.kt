package pt.rasto.app.data

import android.content.Context
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import java.io.File
import java.security.KeyStore
import java.time.YearMonth
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import pt.rasto.app.R
import pt.rasto.app.Strings

@Serializable
data class Saved(
    val flights: List<SavedFlight> = emptyList(),
    val filter: RadarFilter = RadarFilter(),
    val secrets: Map<String, String> = emptyMap(),
    val unitsMonth: String = "",
    val units: Int = 0,
    val displayName: String = "",
    val notify: Boolean = false,
)

/**
 * Everything the user saves lives in a private file of the app; keys are encrypted with the Android
 * Keystore.
 */
class Store(context: Context, scope: CoroutineScope) {
    private val file = AtomicFile(File(context.filesDir, "rasto.json"))
    private val state = MutableStateFlow(read())
    val data: StateFlow<Saved> = state

    init {
        scope.launch(Dispatchers.IO) { state.drop(1).collect { write(it) } }
    }

    private fun read(): Saved = runCatching {
        json.decodeFromString<Saved>(file.readFully().decodeToString())
    }
        .getOrDefault(Saved())

    @Synchronized
    private fun write(s: Saved) {
        val out = file.startWrite()
        try {
            out.write(json.encodeToString(Saved.serializer(), s).encodeToByteArray())
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }

    fun edit(change: (Saved) -> Saved) = state.update(change)

    /** Writes now, without waiting for the collector. For when the process may end right after. */
    fun flush() = write(state.value)

    fun put(f: SavedFlight) = edit { s -> s.copy(flights = s.flights.filter { it.id != f.id } + f) }

    fun change(id: String, by: (SavedFlight) -> SavedFlight) = edit { s ->
        s.copy(flights = s.flights.map { if (it.id == id) by(it) else it })
    }

    fun remove(id: String) = edit { s -> s.copy(flights = s.flights.filter { it.id != id }) }

    fun secret(name: String): String? =
        state.value.secrets[name]?.let { runCatching { Vault.open(it) }.getOrNull() }

    fun setSecret(name: String, value: String) = edit { s ->
        s.copy(
            secrets =
                if (value.isBlank()) s.secrets - name
                else s.secrets + (name to Vault.seal(value.trim()))
        )
    }

    fun spend(n: Int) = edit { s ->
        YearMonth.now().toString().let { m ->
            s.copy(unitsMonth = m, units = (if (s.unitsMonth == m) s.units else 0) + n)
        }
    }
}

private object Vault {
    private const val ALIAS = "rasto-keys"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let {
            return it
        }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(
                        ALIAS,
                        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                    )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build()
            )
            generateKey()
        }
    }

    fun seal(s: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        return Base64.encodeToString(c.iv + c.doFinal(s.encodeToByteArray()), Base64.NO_WRAP)
    }

    fun open(s: String): String {
        val b = Base64.decode(s, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 0, 12))
        return c.doFinal(b, 12, b.size - 12).decodeToString()
    }
}

/**
 * Sharing without a server: the whole flight travels inside the code. The booking code, seat and
 * notes are never included.
 */
object Share {
    fun link(f: SavedFlight, who: String): String =
        Uri.Builder()
            .scheme("rasto")
            .authority("flight")
            .appendQueryParameter("number", f.number)
            .appendQueryParameter("date", f.date)
            .appendQueryParameter("from", f.from)
            .appendQueryParameter("to", f.to)
            .apply {
                f.depUtc?.let { appendQueryParameter("departs", "$it") }
                f.arrUtc?.let { appendQueryParameter("arrives", "$it") }
                if (f.airlineName.isNotBlank()) appendQueryParameter("airline", f.airlineName)
                if (who.isNotBlank()) appendQueryParameter("who", who)
            }
            .build()
            .toString()

    fun read(text: String, dir: Directory): SavedFlight? {
        val u = Regex("rasto://flight\\?\\S+").find(text)?.value?.let(Uri::parse) ?: return null
        val from = dir.airport(u.getQueryParameter("from")) ?: return null
        val to = dir.airport(u.getQueryParameter("to")) ?: return null
        val date =
            u.getQueryParameter("date")?.takeIf {
                runCatching { java.time.LocalDate.parse(it) }.isSuccess
            } ?: return null
        val number =
            pt.rasto.app.domain.FlightNumber.parse(u.getQueryParameter("number").orEmpty())
                ?: return null
        return SavedFlight(
            UUID.randomUUID().toString(),
            number.toString(),
            number.airline.takeIf { it.length == 2 }.orEmpty(),
            u.getQueryParameter("airline").orEmpty().take(60),
            from.icao,
            to.icao,
            date,
            u.getQueryParameter("departs")?.toLongOrNull(),
            u.getQueryParameter("arrives")?.toLongOrNull(),
            friend =
                u.getQueryParameter("who").orEmpty().take(40).ifBlank { Strings[R.string.friend] },
        )
    }
}
