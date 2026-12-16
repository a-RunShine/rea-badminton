package cn.edu.swun.badminton.cardkey

import android.content.Context
import java.util.UUID

/**
 * SharedPreferences 实现：文件 `cardkey`，写入用 `commit()`，激活结果落盘后
 * 才算通过；进程被杀也不会丢。
 */
class SharedPreferencesCardKeyStore(context: Context) : CardKeyStore {
    private val preferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    override fun load(): CardKeyState {
        val existing = preferences.getString(KEY_INSTALL_ID, null)
        val installId = existing?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString().also {
            preferences.edit().putString(KEY_INSTALL_ID, it).commit()
        }
        return CardKeyState(
            installId = installId,
            activated = preferences.getBoolean(KEY_ACTIVATED, false),
            serial = preferences.getString(KEY_SERIAL, null),
        )
    }

    override fun save(state: CardKeyState) {
        preferences.edit()
            .putString(KEY_INSTALL_ID, state.installId)
            .putBoolean(KEY_ACTIVATED, state.activated)
            .apply {
                if (state.serial != null) putString(KEY_SERIAL, state.serial) else remove(KEY_SERIAL)
            }
            .commit()
    }

    private companion object {
        const val FILE = "cardkey"
        const val KEY_INSTALL_ID = "install_id"
        const val KEY_ACTIVATED = "activated"
        const val KEY_SERIAL = "serial"
    }
}
