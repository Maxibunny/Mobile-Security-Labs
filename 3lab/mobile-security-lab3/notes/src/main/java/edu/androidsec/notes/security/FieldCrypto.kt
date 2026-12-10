package edu.androidsec.notes.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

// Шифротекст включает тег аутентификации GCM; IV хранится отдельно и не является секретом.
data class EncryptedField(val cipher: ByteArray, val iv: ByteArray)

/** Ключ не экспортируется; AndroidKeyStore генерирует случайный IV при каждом init. */
object FieldCrypto {
    private const val ALIAS = "notes_lab4_aes_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    // Ищем ключ по alias. При шифровании создаём его один раз; при чтении потеря ключа — ошибка.
    @Synchronized private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = store.getKey(ALIAS, null)
        if (existing != null) return existing as SecretKey
        check(create) { "Ключ шифрования недоступен" }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            // Разрешаем только AES-GCM без padding; случайные IV обязательны, ключ длиной 256 бит.
            init(KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).setRandomizedEncryptionRequired(true).build())
            generateKey()
        }
    }

    // Новый Cipher и init без переданного IV: AndroidKeyStore сам создаёт случайный IV.
    fun encrypt(value: String, field: String): EncryptedField {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key(true))
        // AAD связывает шифротекст с назначением поля (например, note.title), не шифруя само имя.
        cipher.updateAAD(field.toByteArray(Charsets.UTF_8))
        return EncryptedField(cipher.doFinal(value.toByteArray(Charsets.UTF_8)), cipher.iv)
    }

    // Для чтения передаём сохранённый IV и длину тега 128 бит. Новый IV здесь не генерируем.
    fun decrypt(value: ByteArray?, iv: ByteArray?, field: String): String {
        require(value != null && iv != null && iv.size == 12) { "Повреждённые данные заметки" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, iv))
        cipher.updateAAD(field.toByteArray(Charsets.UTF_8))
        // doFinal проверяет тег GCM; подмена шифротекста, IV или AAD вызывает ошибку.
        return cipher.doFinal(value).toString(Charsets.UTF_8)
    }
}
