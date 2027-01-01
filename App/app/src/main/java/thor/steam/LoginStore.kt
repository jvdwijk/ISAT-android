// SPDX-License-Identifier: MIT
// Shared code from Thor-Steam. Change it there and run sync.js, not in an app's copy.
package thor.steam

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** A saved sign-in: the account's login name and Steam's refresh token. Never a password. */
class SteamLogin(val account: String, val token: String) {
    override fun equals(other: Any?) = other is SteamLogin && other.account == account && other.token == token
    override fun hashCode() = 31 * account.hashCode() + token.hashCode()
    /** Without the token, so it can't end up in a log. */
    override fun toString() = "SteamLogin(…)"
}

/** Where the encrypted login lives. */
interface LoginSlot {
    fun read(): ByteArray?
    fun write(bytes: ByteArray)
    fun clear()
}

/** A login in shared preferences, as Base64 text. */
class PrefsSlot(private val prefs: SharedPreferences, private val name: String = "login") : LoginSlot {
    override fun read(): ByteArray? = prefs.getString(name, null)?.let { Base64.getDecoder().decode(it) }
    override fun write(bytes: ByteArray) = prefs.edit().putString(name, Base64.getEncoder().encodeToString(bytes)).apply()
    override fun clear() = prefs.edit().remove(name).apply()
}

/** Writes [file] in one go: after a crash or a full disk the old one is still whole. */
internal fun writeWhole(file: File, bytes: ByteArray) {
    file.parentFile?.mkdirs()
    val tmp = File(file.path + ".tmp")
    tmp.writeBytes(bytes)
    Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
}

/** A login in a file of its own. */
class FileSlot(private val file: File) : LoginSlot {
    override fun read(): ByteArray? = file.takeIf { it.isFile }?.readBytes()
    override fun write(bytes: ByteArray) = writeWhole(file, bytes)
    override fun clear() { file.delete() }
}

/** The key that encrypts the login. */
interface LoginKey {
    fun get(): SecretKey
    fun delete()
}

/** A key that can't leave the device. [alias] must stay what the app already uses, or its saved login becomes unreadable. */
class KeystoreKey(private val alias: String) : LoginKey {
    private fun keystore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    override fun get(): SecretKey {
        (keystore().getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
        }.generateKey()
    }

    override fun delete() { runCatching { keystore().deleteEntry(alias) } }
}

/**
 * The saved login, encrypted (AES-GCM: 12 bytes IV, then the text and its tag). The same format as the apps had
 * before this code was shared, so existing logins keep working.
 */
class LoginStore(private val slot: LoginSlot, private val key: LoginKey) {
    /** The login, or null when there is none or it can't be read. */
    @Synchronized
    fun read(): SteamLogin? = try {
        slot.read()?.let { raw ->
            val c = Cipher.getInstance(CIPHER).apply { init(Cipher.DECRYPT_MODE, key.get(), GCMParameterSpec(128, raw, 0, IV)) }
            val o = JSONObject(String(c.doFinal(raw, IV, raw.size - IV)))
            SteamLogin(o.getString("account"), o.getString("token"))
        }
    } catch (e: Exception) { null }

    @Synchronized
    fun write(login: SteamLogin) {
        val c = Cipher.getInstance(CIPHER).apply { init(Cipher.ENCRYPT_MODE, key.get()) }
        slot.write(c.iv + c.doFinal(JSONObject().put("account", login.account).put("token", login.token).toString().toByteArray()))
    }

    /** Forgets the login on this device. Steam keeps listing the device until the player removes it there. */
    @Synchronized
    fun clear() {
        slot.clear()
        key.delete()
    }

    /** Forgets [login], unless the player has signed in again since. */
    @Synchronized
    fun clearIf(login: SteamLogin) { if (read() == login) clear() }

    private companion object {
        const val CIPHER = "AES/GCM/NoPadding"
        const val IV = 12
    }
}
