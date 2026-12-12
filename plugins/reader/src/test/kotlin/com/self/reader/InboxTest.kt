package com.self.reader

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class InboxTest {
    @Test fun completeInOrderOnlyWithFinalMarker() {
        fun row(part: Int, value: String) = JsonArray(listOf("guide","2","文章","野外","https://example.org/guide",part.toString(),"2",when(part){0->"完成";1->"原文";else->"整理版"},value).map(::JsonPrimitive))
        val done = row(0,"END")
        val start = row(1,"潮位")
        val end = row(2,"摘要")
        assertTrue(deliveries(JsonArray(listOf(done,start))).isEmpty())
        assertTrue(deliveries(JsonArray(listOf(start,end))).isEmpty())
        assertEquals("## 原文\n\n潮位\n\n## 整理版\n\n摘要",deliveries(JsonArray(listOf(end,done,start,start))).single().text)
        for (bad in listOf(row(1,"=公式"),row(1,"冲突"),row(3,"越界"))) {
            assertTrue(runCatching { deliveries(JsonArray(listOf(start,end,done,bad))) }.isFailure)
        }
    }
}
