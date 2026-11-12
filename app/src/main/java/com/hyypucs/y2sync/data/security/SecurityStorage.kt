package com.hyypucs.y2sync.data.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SecurityStorage @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val masterKey = MasterKey.Builder(context)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()

    private val sharedPreferences: SharedPreferences = EncryptedSharedPreferences.create(
        context,
        "y2sync_secure_prefs",
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    fun saveServerPassword(serverId: Long, password: String) {
        sharedPreferences.edit()
            .putString(getServerPasswordKey(serverId), password)
            .apply()
    }

    fun getServerPassword(serverId: Long): String? {
        return sharedPreferences.getString(getServerPasswordKey(serverId), null)
    }

    fun removeServerPassword(serverId: Long) {
        sharedPreferences.edit()
            .remove(getServerPasswordKey(serverId))
            .apply()
    }

    private fun getServerPasswordKey(serverId: Long): String = "server_pwd_$serverId"
}
