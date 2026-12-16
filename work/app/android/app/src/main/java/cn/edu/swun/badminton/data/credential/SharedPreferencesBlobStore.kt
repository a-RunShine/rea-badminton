package cn.edu.swun.badminton.data.credential

import android.content.SharedPreferences

/**
 * 凭证密文单独放一个 SharedPreferences 文件。
 *
 * 用 `commit()` 而不是 `apply()`：删除账号后立刻断电/被杀也不能让密文复活。
 */
class SharedPreferencesBlobStore(
    private val preferences: SharedPreferences,
) : BlobStore {
    override fun get(key: String): String? = preferences.getString(key, null)

    override fun put(key: String, value: String) {
        preferences.edit().putString(key, value).commit()
    }

    override fun remove(key: String) {
        preferences.edit().remove(key).commit()
    }

    override fun keys(): Set<String> = preferences.all.keys.toSet()
}
