package app.flickpanel.config

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import app.flickpanel.ha.HaCredentials
import app.flickpanel.ha.parseServer
import org.json.JSONException
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec

private const val LAYOUT = "layout"
private const val SERVER = "server"
private const val TOKEN_IV = "token_iv"
private const val TOKEN_DATA = "token_data"
private const val REMOTE_IV = "remote_iv"
private const val REMOTE_DATA = "remote_data"
private const val REMOTE_NAME = "remote_name"
private const val DEVICE_ID = "remote_device_id"
private const val PIN_SALT = "pin_salt"
private const val PIN_HASH = "pin_hash"
private const val PIN_FAILURES = "pin_failures"
private const val PIN_WAIT = "pin_wait"
private const val TOKEN_CIPHER = "AES/GCM/NoPadding"
private const val CONNECTION_KEY = "flick_panel_connection"

internal class PanelStoreProblem(message: String) : Exception(message)

internal data class SavedPanel(
    val configured: Boolean, val config: PanelConfig, val credentials: HaCredentials?, val remote: SavedRemote?,
    val layoutUnreadable: Boolean = false,
)

internal class SavedRemote(val webhookId: String, val name: String) {
    override fun toString() = "SavedRemote(redacted)"
}

internal fun restoreSavedPanel(
    layout: String?, configured: Boolean, credentials: HaCredentials?, remote: SavedRemote?,
): SavedPanel {
    val config = try {
        layout?.let(PanelConfigCodec::decode)
    } catch (_: JSONException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
    return SavedPanel(configured, config ?: PanelConfig(), credentials, remote, layout != null && config == null)
}

internal class PanelStore(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences("panel", Context.MODE_PRIVATE))

    private val keys by lazy { KeyStore.getInstance("AndroidKeyStore").apply { load(null) } }

    @Synchronized
    fun read(): SavedPanel {
        val stored = prefs.all
        // Only an empty store is a new installation. Never offer to replace a missing setup PIN.
        if (stored.isNotEmpty() && (stored[PIN_HASH] as? String).isNullOrBlank()) {
            throw PanelStoreProblem("Saved setup is incomplete")
        }
        val credentials = readCredentials()
        return restoreSavedPanel(
            layout = stored[LAYOUT]?.let { it as? String ?: "" },
            configured = stored.isNotEmpty(),
            credentials = credentials,
            remote = credentials?.let { readRemote(it.server.toString()) },
        )
    }

    private fun readCredentials(): HaCredentials? {
        val url = prefs.all[SERVER] as? String ?: return null
        val token = readSecret(TOKEN_IV, TOKEN_DATA, url) ?: return null
        return runCatching { HaCredentials(parseServer(url), token) }.getOrNull()
    }

    @Synchronized
    fun connect(credentials: HaCredentials, config: PanelConfig, newPin: String? = null): SavedRemote? {
        val url = credentials.server.toString()
        val prior = readCredentials()
        val remote = if (prior != null && prior.server == credentials.server && prior.token == credentials.token) readRemote(url) else null
        val edit = prefs.edit().putString(SERVER, url)
        if (remote == null) edit.remove(REMOTE_IV).remove(REMOTE_DATA).remove(REMOTE_NAME)
        writeSecret(edit, TOKEN_IV, TOKEN_DATA, url, credentials.token)
        if (newPin != null) {
            require(validPin(newPin)) { "Choose a PIN with 4 to 8 digits" }
            val salt = ByteArray(16).also(SecureRandom()::nextBytes)
            edit.putString(LAYOUT, PanelConfigCodec.encode(config))
                .putString(PIN_SALT, encode(salt))
                .putString(PIN_HASH, encode(derive(newPin, salt)))
                .remove(PIN_FAILURES)
                .remove(PIN_WAIT)
        }
        edit.saveOrThrow("Couldn't save the connection")
        return remote
    }

    private fun readRemote(server: String): SavedRemote? {
        val id = readSecret(REMOTE_IV, REMOTE_DATA, remoteBinding(server))
        val name = prefs.all[REMOTE_NAME] as? String
        return if (id.isNullOrBlank() || name.isNullOrBlank()) null else SavedRemote(id, name)
    }

    @Synchronized
    fun deviceId(): String {
        prefs.getString(DEVICE_ID, null)?.let { return it }
        val id = UUID.randomUUID().toString()
        prefs.edit().putString(DEVICE_ID, id).saveOrThrow("Couldn't save the tablet ID")
        return id
    }

    @Synchronized
    fun saveRemote(registration: SavedRemote) {
        val server = prefs.getString(SERVER, null) ?: throw PanelStoreProblem("Connect Home Assistant first")
        val edit = prefs.edit().putString(REMOTE_NAME, registration.name)
        writeSecret(edit, REMOTE_IV, REMOTE_DATA, remoteBinding(server), registration.webhookId)
        edit.saveOrThrow("Couldn't save remote control")
    }

    @Synchronized
    fun clearRemote() {
        prefs.edit().remove(REMOTE_IV).remove(REMOTE_DATA).remove(REMOTE_NAME)
            .saveOrThrow("Couldn't unlink remote control")
    }

    private fun remoteBinding(server: String) = "$server#panel-remote"

    private fun readSecret(ivKey: String, dataKey: String, binding: String): String? = runCatching {
        val iv = prefs.getString(ivKey, null)?.let(::decode) ?: return null
        val data = prefs.getString(dataKey, null)?.let(::decode) ?: return null
        val key = existingKey() ?: return null
        val cipher = Cipher.getInstance(TOKEN_CIPHER)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        cipher.updateAAD(binding.toByteArray())
        cipher.doFinal(data).toString(Charsets.UTF_8)
    }.getOrNull()

    private fun writeSecret(edit: SharedPreferences.Editor, ivKey: String, dataKey: String, binding: String, value: String) {
        val cipher = Cipher.getInstance(TOKEN_CIPHER)
        cipher.init(Cipher.ENCRYPT_MODE, existingKey() ?: createKey())
        cipher.updateAAD(binding.toByteArray())
        edit.putString(ivKey, encode(cipher.iv)).putString(dataKey, encode(cipher.doFinal(value.toByteArray())))
    }

    @Synchronized
    fun save(config: PanelConfig) {
        prefs.edit().putString(LAYOUT, PanelConfigCodec.encode(config)).saveOrThrow("Couldn't save the layout")
    }

    @Synchronized
    fun verify(pin: String): Boolean {
        val now = System.currentTimeMillis()
        if (prefs.getLong(PIN_WAIT, 0) > now) throw PanelStoreProblem("Too many attempts. Try again in a minute.")
        val salt = prefs.getString(PIN_SALT, null) ?: return false
        val hash = prefs.getString(PIN_HASH, null) ?: return false
        val correct = validPin(pin) && MessageDigest.isEqual(derive(pin, decode(salt)), decode(hash))
        val failures = if (correct) 0 else prefs.getInt(PIN_FAILURES, 0) + 1
        val delay = failures >= 5
        prefs.edit().putInt(PIN_FAILURES, if (delay) 0 else failures)
            .putLong(PIN_WAIT, if (delay) now + 60_000 else 0).saveOrThrow("Couldn't verify the PIN")
        return correct
    }

    private fun existingKey() = keys.getKey(CONNECTION_KEY, null) as? SecretKey

    private fun createKey(): SecretKey = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
        init(KeyGenParameterSpec.Builder(CONNECTION_KEY, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build())
    }.generateKey()

    private fun SharedPreferences.Editor.saveOrThrow(message: String) {
        // Android updates memory before writing to disk. Roll back a failed edit so a later
        // layout, connection or PIN save cannot persist it.
        synchronized(prefs) {
            val previous = prefs.all.toMap()
            val saved = try { commit() } catch (_: Exception) { false }
            if (saved) return

            try {
                val rollback = prefs.edit().clear()
                previous.forEach { (key, value) ->
                    when (value) {
                        is String -> rollback.putString(key, value)
                        is Int -> rollback.putInt(key, value)
                        is Long -> rollback.putLong(key, value)
                        is Boolean -> rollback.putBoolean(key, value)
                        is Float -> rollback.putFloat(key, value)
                        is Set<*> -> {
                            @Suppress("UNCHECKED_CAST")
                            rollback.putStringSet(key, value as Set<String>)
                        }
                    }
                }
                rollback.apply()
            } catch (_: Exception) {
                // Report the original operation even when storage is still unavailable.
            }
            throw PanelStoreProblem(message)
        }
    }

    private fun derive(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, 150_000, 256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
        finally { spec.clearPassword() }
    }

    private fun encode(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun decode(value: String) = Base64.decode(value, Base64.NO_WRAP)
}

internal fun validPin(pin: String): Boolean = pin.length in 4..8 && pin.all { it in '0'..'9' }
