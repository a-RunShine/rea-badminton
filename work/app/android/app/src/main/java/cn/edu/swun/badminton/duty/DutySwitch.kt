package cn.edu.swun.badminton.duty

import cn.edu.swun.badminton.data.DutyStore
import kotlinx.coroutines.flow.first

/** 闹钟的开/关，实现放在 Android 侧，测试用假实现。 */
interface DutyAlarmPort {
    fun schedule()

    fun cancel()

    /** 今天 17:50 已过、18:05 之前才打开开关时，补跑一次。 */
    fun runNow()
}

/** 状态机里开关需要的那两步：关开关立刻停，窗口内重开按当前时间接续。 */
interface DutyCoordinatorControl {
    suspend fun stopByUser()

    suspend fun wakeupAt(nowMillis: Long)
}

/** 前台服务的拉起与停止，Android 实现走 Context，测试用假实现。 */
interface DutyServiceControl {
    fun start(stage: DutyWakeStage?)

    fun stop()
}

/**
 * 值守开关的唯一入口：先落盘，再排/撤闹钟，同时控制状态机与前台服务。
 *
 * 关掉时撤掉当晚剩余与明天闹钟、停掉状态机正在等待/抢场的协程并停服务；
 * 打开时排好今晚剩余 + 明天三段闹钟，窗口内（17:50~18:05）立刻拉起服务补跑。
 * 进程重启后 [sync] 按持久化状态重排，避免「开关开着但闹钟没了」。
 */
class DutySwitch(
    private val store: DutyStore,
    private val alarms: DutyAlarmPort,
    private val coordinator: DutyCoordinatorControl = NoopCoordinator,
    private val service: DutyServiceControl = AlarmServiceAdapter(alarms),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    suspend fun set(on: Boolean) {
        store.set(on)
        if (!on) {
            alarms.cancel()
            runCatching { coordinator.stopByUser() }
            runCatching { service.stop() }
            return
        }
        alarms.schedule()
        startTodayIfWindowIsClosing()
    }

    /**
     * 只按持久化状态重排/撤销，不补跑、不碰状态机。
     *
     * 开机广播、服务收工后都走这里：Android 15+ 不允许开机直接拉起前台服务，
     * 服务自己失败后也不该立刻再拉起一次，避免失败重启循环。
     */
    suspend fun sync() {
        if (store.observe().first()) alarms.schedule() else alarms.cancel()
    }

    /**
     * 用户主动打开 App 时调用。除了补排闹钟，如果今天 17:50 已过、18:05 之前，
     * 说明今晚的闹钟可能被系统清掉了，立刻拉起服务补跑（服务内按当前时间接续）。
     * 开机广播不走这里，所以不会在开机时启动前台服务。
     */
    suspend fun onUserOpened() {
        if (!store.observe().first()) {
            alarms.cancel()
            return
        }
        alarms.schedule()
        startTodayIfWindowIsClosing()
    }

    private fun startTodayIfWindowIsClosing() {
        if (DutySchedule.shouldStartImmediately(clock())) {
            runCatching { service.start(null) }
        }
    }

    private object NoopCoordinator : DutyCoordinatorControl {
        override suspend fun stopByUser() = Unit
        override suspend fun wakeupAt(nowMillis: Long) = Unit
    }

    private class AlarmServiceAdapter(
        private val alarms: DutyAlarmPort,
    ) : DutyServiceControl {
        override fun start(stage: DutyWakeStage?) {
            alarms.runNow()
        }

        override fun stop() = Unit
    }
}
