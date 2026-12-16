package cn.edu.swun.badminton.duty

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import cn.edu.swun.badminton.engine.TargetDate
import java.time.Instant
import java.time.ZoneId

/**
 * 主页面要提示的设备状态：低电、省电模式、手机时区不是学校时区。
 * 这些不改变值守逻辑，只影响界面上的风险提示。
 */
data class DeviceConditions(
    val batteryPercent: Int?,
    val powerSave: Boolean,
    val zoneIsSchool: Boolean,
)

object DeviceConditionsReader {
    fun read(context: Context): DeviceConditions {
        // 用 ACTION_BATTERY_CHANGED 的粘性广播；它和状态栏电量一致，
        // 模拟器和真机都能读到，BATTERY_PROPERTY_CAPACITY 在部分设备上会返回 -1。
        val battery = runCatching {
            val intent = context.registerReceiver(
                null,
                IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            ) ?: return@runCatching null
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            if (level < 0 || scale <= 0) null else level * 100 / scale
        }.getOrNull()

        val powerSave = runCatching {
            context.getSystemService(PowerManager::class.java)?.isPowerSaveMode ?: false
        }.getOrDefault(false)

        val zoneIsSchool = runCatching {
            val offset = ZoneId.systemDefault().rules.getOffset(Instant.now())
            offset == TargetDate.schoolZone
        }.getOrDefault(true)

        return DeviceConditions(
            batteryPercent = battery,
            powerSave = powerSave,
            zoneIsSchool = zoneIsSchool,
        )
    }
}
