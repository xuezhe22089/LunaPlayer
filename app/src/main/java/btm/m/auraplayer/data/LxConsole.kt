package btm.m.auraplayer.data

/**
 * 脚本诊断日志的环形缓冲。落雪音源出问题时，用户能在设置页直接看到脚本自己的
 * `console.log` 与请求失败原因，不必每次都抓 logcat。
 */
class LxConsole(private val capacity: Int = 300) {
    private val entries = ArrayDeque<String>(capacity)
    private val lock = Any()

    fun append(line: String) {
        synchronized(lock) {
            if (entries.size >= capacity) entries.removeFirst()
            entries.addLast(line.take(600))
        }
        // 同时镜像到 logcat，排错时不用依赖界面：
        // adb logcat -d | grep AuraLx
        android.util.Log.d("AuraLx", line.take(600))
    }

    fun snapshot(): List<String> = synchronized(lock) { entries.toList() }

    fun clear() = synchronized(lock) { entries.clear() }
}
