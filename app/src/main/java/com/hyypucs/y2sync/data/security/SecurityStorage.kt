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
    private val sharedPreferences: SharedPreferences = createEncryptedPrefs(context)

    fun saveServerPassword(serverId: Long, password: String) {
        sharedPreferences.edit()
            .putString(getServerPasswordKey(serverId), password)
            .apply()
    }

    fun getServerPassword(serverId: Long): String? {
        // 키스토어 키 손상 등으로 복호화에 실패하면 크래시 대신 "저장된 비밀번호 없음"으로 취급
        return try {
            sharedPreferences.getString(getServerPasswordKey(serverId), null)
        } catch (_: Exception) {
            null
        }
    }

    fun removeServerPassword(serverId: Long) {
        sharedPreferences.edit()
            .remove(getServerPasswordKey(serverId))
            .apply()
    }

    private fun getServerPasswordKey(serverId: Long): String = "server_pwd_$serverId"

    // SFTP 호스트 키 (TOFU: 최초 접속 시 저장, 이후 접속에서 대조)
    fun saveSftpHostKey(serverId: Long, keyBase64: String) {
        sharedPreferences.edit()
            .putString(getSftpHostKeyKey(serverId), keyBase64)
            .apply()
    }

    fun getSftpHostKey(serverId: Long): String? {
        return try {
            sharedPreferences.getString(getSftpHostKeyKey(serverId), null)
        } catch (_: Exception) {
            null
        }
    }

    fun removeSftpHostKey(serverId: Long) {
        sharedPreferences.edit()
            .remove(getSftpHostKeyKey(serverId))
            .apply()
    }

    private fun getSftpHostKeyKey(serverId: Long): String = "sftp_hostkey_$serverId"

    companion object {
        private const val PREFS_NAME = "y2sync_secure_prefs"

        private fun createEncryptedPrefs(context: Context): SharedPreferences {
            return try {
                buildPrefs(context)
            } catch (_: Exception) {
                // 기기 이전/복원 등으로 기존 암호화 저장소가 깨진 경우 초기화 후 재생성
                // (저장돼 있던 비밀번호는 다시 입력해야 하지만 앱이 기동 불가 상태가 되는 것보다 안전)
                try {
                    context.deleteSharedPreferences(PREFS_NAME)
                } catch (_: Exception) {
                }
                buildPrefs(context)
            }
        }

        private fun buildPrefs(context: Context): SharedPreferences {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            return EncryptedSharedPreferences.create(
                context,
                PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }
    }
}
