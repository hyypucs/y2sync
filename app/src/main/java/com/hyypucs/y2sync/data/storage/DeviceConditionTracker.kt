package com.hyypucs.y2sync.data.storage

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DeviceConditionTracker @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val prefs = context.getSharedPreferences("device_condition_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_LAST_WIFI_AND_CHARGING_TIME = "last_wifi_and_charging_time"
        // 최근 24시간 이내에 Wi-Fi + 충전 상태였던 이력이 있으면 구글포토 백업 조건 충족으로 판단
        const val BACKUP_WINDOW_MILLIS = 24L * 60 * 60 * 1000
    }

    /**
     * 현재 기기가 Wi-Fi에 연결되어 있는지 확인합니다.
     */
    fun isWifiConnected(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val activeNetwork = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(activeNetwork) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    /**
     * 현재 기기가 전원에 연결(충전 중)되어 있는지 확인합니다.
     */
    fun isCharging(): Boolean {
        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return false
        val status = batteryIntent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        return status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
    }

    /**
     * 현재 Wi-Fi와 충전 상태를 동시에 확인하고, 조건 만족 시 최근 타임스탬프를 갱신합니다.
     */
    fun checkAndRecordCondition(): Boolean {
        val wifi = isWifiConnected()
        val charging = isCharging()
        if (wifi && charging) {
            recordWifiAndChargingTimestamp()
            return true
        }
        return false
    }

    /**
     * Wi-Fi 및 충전 상태가 만족된 시각을 저장합니다.
     */
    fun recordWifiAndChargingTimestamp(time: Long = System.currentTimeMillis()) {
        prefs.edit().putLong(KEY_LAST_WIFI_AND_CHARGING_TIME, time).apply()
    }

    /**
     * 최근 N시간 이내에 Wi-Fi + 충전 상태가 유지된 이력이 있는지 확인합니다.
     */
    fun hasRecentWifiAndChargingHistory(windowMillis: Long = BACKUP_WINDOW_MILLIS): Boolean {
        val lastTime = prefs.getLong(KEY_LAST_WIFI_AND_CHARGING_TIME, 0L)
        if (lastTime == 0L) return false
        return (System.currentTimeMillis() - lastTime) <= windowMillis
    }

    /**
     * 현재 만족 중이거나, 최근에 만족했던 이력이 있는지 종합 평가합니다.
     */
    fun isSafeForBackupRetention(): Boolean {
        if (checkAndRecordCondition()) return true
        return hasRecentWifiAndChargingHistory()
    }
}
