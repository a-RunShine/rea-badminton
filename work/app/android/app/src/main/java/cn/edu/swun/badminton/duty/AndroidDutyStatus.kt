package cn.edu.swun.badminton.duty

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager

/** 读取「网络通不通、电量多少」，只用于 17:50 提醒的正文。 */
class AndroidDutyStatus(private val context: Context) : DutyStatusProbe {

    override fun probe(): DutyEnvironment = DutyEnvironment(
        networkUp = isNetworkUp(),
        batteryPercent = batteryPercent(),
    )

    private fun isNetworkUp(): Boolean {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun batteryPercent(): Int? {
        val manager = context.getSystemService(BatteryManager::class.java) ?: return null
        val level = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        return level.takeIf { it in 0..100 }
    }
}
