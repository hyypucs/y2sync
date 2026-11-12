package com.hyypucs.y2sync.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.hyypucs.y2sync.data.storage.DeviceConditionTracker
import com.hyypucs.y2sync.worker.WorkScheduler

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            WorkScheduler.schedulePeriodicWork(context)
            NetworkMonitor.register(context.applicationContext)
        }
    }
}

object NetworkMonitor {
    private var isRegistered = false

    fun register(context: Context) {
        if (isRegistered) return
        val tracker = DeviceConditionTracker(context.applicationContext)
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()

        try {
            cm.registerNetworkCallback(request, object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    // Wi-Fi 연결 감지 시 상태 기록 및 다운로드 Worker 즉시 재개 트리거
                    tracker.checkAndRecordCondition()
                    WorkScheduler.triggerImmediateDownload(context, wifiOnly = true)
                }
            })
            isRegistered = true
        } catch (_: Exception) {}
    }
}
