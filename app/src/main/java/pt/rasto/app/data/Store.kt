package pt.rasto.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import java.io.File
import java.security.KeyStore
import java.time.YearMonth
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/** Where the map was left. */
@Serializable data class MapSpot(val lat: Double, val lon: Double, val zoom: Double)

/** A place chosen before, by its airports: its name depends on the language. */
@Serializable data class RecentPlace(val label: String, val icao: List<String>)

@Serializable
data class Saved(
    @SerialName("flights") internal val records: List<SavedFlight> = emptyList(),
    val filter: RadarFilter = RadarFilter(),
    val secrets: Map<String, String> = emptyMap(),
    val unitsMonth: String = "",
    val units: Int = 0,
    val notify: Boolean = false,
    val map: MapSpot? = null,
    val recent: List<RecentPlace> = emptyList(),
) {
    // Preserve imported records from older installs, but exclude them from trips and alerts.
    @Transient val flights = records.filter { it.legacyOwner == null }
}

/**
 * Everything the user saves lives in a private file of the app; keys are encrypted with the Android
 * Keystore.
 */
class Store(context: Context, scope: CoroutineScope) {
    private val file = AtomicFile(File(context.filesDir, "rasto.json"))
    private val state = MutableStateFlow(read())
    val data: StateFlow<Saved> = state

    init {
        // Subscribe before the first edit can occur. Writes resume on the IO dispatcher.
        scope.launch(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) {
            state.drop(1).collect { flush() }
        }
    }

    private fun read(): Saved = runCatching {
        json.decodeFromString<Saved>(file.readFully().decodeToString())
    }
        .getOrDefault(Saved())

    /** Read the latest state under the lock so an older pending write cannot undo a flush. */
    @Synchronized
    fun flush() {
        val s = state.value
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

    fun put(f: SavedFlight) = edit { s -> s.copy(records = s.records.filter { it.id != f.id } + f) }

    fun change(id: String, by: (SavedFlight) -> SavedFlight) = edit { s ->
        s.copy(records = s.records.map { if (it.id == id) by(it) else it })
    }

    fun remove(id: String) = edit { s -> s.copy(records = s.records.filter { it.id != id }) }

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
