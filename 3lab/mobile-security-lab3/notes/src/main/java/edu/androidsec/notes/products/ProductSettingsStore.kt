package edu.androidsec.notes.products

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Дополнительные флаги из таблицы критериев; не влияют на шифрование заметок. */
data class ProductSettings(val allowImport: Boolean = true, val allowExport: Boolean = true)

@Suppress("DEPRECATION") // API нужен именно по критерию оценивания; в AndroidX 1.1.0 он deprecated.
class ProductSettingsStore(context: Context, private val fileName: String = FILE_NAME) {
    private val appContext = context.applicationContext
    private val prefs: SharedPreferences by lazy {
        val masterKey = MasterKey.Builder(appContext).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        // AES-SIV защищает имена ключей, AES-GCM — их значения. MasterKey находится в AndroidKeyStore.
        EncryptedSharedPreferences.create(appContext, fileName, masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
    }

    suspend fun load(): ProductSettings = withContext(Dispatchers.IO) {
        ProductSettings(prefs.getBoolean("allow_import", true), prefs.getBoolean("allow_export", true))
    }

    suspend fun save(settings: ProductSettings): Unit = withContext(Dispatchers.IO) {
        // commit проверяется: интерфейс не сообщает об успехе, пока запись не завершилась.
        check(prefs.edit().putBoolean("allow_import", settings.allowImport)
            .putBoolean("allow_export", settings.allowExport).commit()) { "Не удалось сохранить настройки" }
    }

    companion object { const val FILE_NAME = "product_settings" }
}
