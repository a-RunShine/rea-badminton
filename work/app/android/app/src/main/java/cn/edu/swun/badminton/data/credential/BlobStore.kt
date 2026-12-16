package cn.edu.swun.badminton.data.credential

/** 只管“把一段已经加密的字符串放到某个 key 下面”。 */
interface BlobStore {
    fun get(key: String): String?
    fun put(key: String, value: String)
    fun remove(key: String)
    fun keys(): Set<String>
}
