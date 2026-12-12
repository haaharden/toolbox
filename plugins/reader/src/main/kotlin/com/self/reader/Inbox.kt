package com.self.reader

import kotlinx.serialization.json.*
import java.net.URI

internal data class Delivery(val documentId: String, val edition: Long, val category: String, val title: String, val source: String, val text: String = "")

internal fun deliveries(rows: JsonArray): List<Delivery> {
    data class Batch(val doc: Delivery, val total: Int, val parts: MutableMap<Int,String> = mutableMapOf(), var complete: Boolean = false)
    require(rows.size < 10000)
    val batches = mutableMapOf<Pair<String,Long>,Batch>()
    for (row in rows) {
        val values = row.jsonArray.map { cell ->
            require(cell.jsonPrimitive.isString)
            cell.jsonPrimitive.content.also { require(it.length <= 32000 && !it.trimStart().startsWith('=')) }
        }
        if (values.firstOrNull() == "documentId") continue
        require(values.size == 9)
        val (id,version,category,title,link) = values
        val edition = version.toLong()
        require(id.matches(Regex("[a-zA-Z0-9_-]{1,96}")) && edition in 1..9007199254740991L && category in listOf("书籍","小说","文章") && title.isNotBlank() && title.length <= 300)
        val source = if (link == "-") "" else link.also {
            val uri = URI(it)
            require(it.length <= 2048 && uri.scheme == "https" && uri.host != null && uri.userInfo == null && uri.rawQuery == null && uri.rawFragment == null)
            require(uri.host.matches(Regex("(?i)[a-z0-9.-]+[.][a-z]{2,}")) && !uri.host.endsWith(".localhost", true))
        }
        val index = values[5].toInt()
        val total = values[6].toInt()
        require(total in 1..500 && index in 0..total)
        val doc = Delivery(id,edition,category,title,source)
        val group = batches.getOrPut(id to edition) { Batch(doc,total) }
        require(group.doc == doc && group.total == total)
        val mode = values[7]
        if (index == 0 && mode == "完成" && values.last() == "END") group.complete = true else {
            require(index > 0 && mode in listOf("仅链接","原文","整理版") && values.last().isNotBlank())
            val text = "## $mode\n\n" + if (mode == "仅链接") "未取得正文。$source" else values.last()
            require(group.parts.put(index,text)?.let { it == text } != false)
        }
    }
    return batches.values.filter { it.complete && it.parts.size == it.total }.map { batch ->
        batch.doc.copy(text = (1..batch.total).joinToString("\n\n") { batch.parts.getValue(it) })
    }
}
