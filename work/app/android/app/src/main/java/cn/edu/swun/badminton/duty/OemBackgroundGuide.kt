package cn.edu.swun.badminton.duty

/** 手机品牌只影响后台设置步骤的文案，不影响调度逻辑。 */
enum class PhoneBrand(val label: String) {
    XIAOMI("小米 / 红米"),
    HUAWEI("华为 / 荣耀"),
    OPPO("OPPO / 一加 / realme"),
    VIVO("vivo / iQOO"),
    SAMSUNG("三星"),
    OTHER("其他品牌"),
}

/**
 * 厂商自启动/后台限制没有公开 API，只能按品牌给步骤，再带用户跳到系统设置页。
 * 判断只看 Build.MANUFACTURER / Build.BRAND，纯字符串，单测可覆盖。
 */
object OemBackgroundGuide {
    fun detect(manufacturer: String, brand: String): PhoneBrand {
        val key = (manufacturer + " " + brand).lowercase()
        return when {
            key.contains("xiaomi") || key.contains("redmi") || key.contains("poco") ->
                PhoneBrand.XIAOMI
            key.contains("huawei") || key.contains("honor") -> PhoneBrand.HUAWEI
            key.contains("oppo") || key.contains("oneplus") || key.contains("realme") ->
                PhoneBrand.OPPO
            key.contains("vivo") || key.contains("iqoo") -> PhoneBrand.VIVO
            key.contains("samsung") -> PhoneBrand.SAMSUNG
            else -> PhoneBrand.OTHER
        }
    }

    fun steps(brand: PhoneBrand): List<String> = when (brand) {
        PhoneBrand.XIAOMI -> listOf(
            "设置 → 应用设置 → 应用管理 → 抢场值守 → 自启动，打开",
            "同一页 → 省电策略，选「无限制」",
            "最近任务里下拉这个 App，点锁图标",
        )
        PhoneBrand.HUAWEI -> listOf(
            "设置 → 应用 → 应用启动管理 → 抢场值守，改成手动管理",
            "把「自启动」「关联启动」「后台活动」都打开",
            "最近任务里下拉这个 App，点锁图标",
        )
        PhoneBrand.OPPO -> listOf(
            "设置 → 应用 → 自启动管理，允许抢场值守自启动",
            "设置 → 电池 → 应用耗电管理 → 抢场值守，允许后台运行",
            "最近任务里下拉这个 App，点锁图标",
        )
        PhoneBrand.VIVO -> listOf(
            "设置 → 应用与权限 → 权限管理 → 自启动，允许抢场值守",
            "设置 → 电池 → 后台高耗电，允许抢场值守",
            "最近任务里下拉这个 App，点锁图标",
        )
        PhoneBrand.SAMSUNG -> listOf(
            "设置 → 电池 → 后台使用限制，把抢场值守加入「永不休眠的应用」",
            "设置 → 应用 → 抢场值守 → 电池，选「不受限制」",
        )
        PhoneBrand.OTHER -> listOf(
            "设置 → 应用 → 抢场值守 → 电池，选「不受限制」",
            "如果有「自启动」开关，允许抢场值守自启动",
        )
    }
}
