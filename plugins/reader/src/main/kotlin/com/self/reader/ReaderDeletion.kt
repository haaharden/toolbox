package com.self.reader

import java.io.File

/** The atomic shelf is the commit point, including after a process interruption. */
internal class ReaderDeletion(private val directory: File) {
    private val staged = Regex("[bm]-[0-9a-f]{64}[.]removing")

    fun recover(removed: Set<String>) {
        directory.listFiles()?.filter { it.name.matches(staged) }?.forEach { file ->
            val original = File(directory, file.name.removeSuffix(".removing"))
            if (original.name.drop(2) in removed) check(file.delete()) { "本机缓存清理未完成，请重新打开书架" }
            else check(file.renameTo(original)) { "本机缓存恢复失败，请检查可用空间" }
        }
    }

    fun remove(id: String, previous: Set<String>, commit: () -> Unit) {
        require(id.matches(Regex("[0-9a-f]{64}")))
        recover(previous)
        try {
            for (prefix in listOf("b-", "m-")) {
                val file = File(directory, prefix + id)
                if (file.exists()) check(file.isFile && file.renameTo(File(directory, file.name + ".removing"))) {
                    "无法移除本机缓存，请稍后重试"
                }
            }
            commit()
        } catch (failure: Exception) {
            recover(previous)
            throw failure
        }
        recover(previous + id)
    }
}
