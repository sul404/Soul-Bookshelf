package com.example.myapplication

import org.junit.Assert.*
import org.junit.Test

class ProgressBufferTest {
    @Test fun thousandsOfScrollFramesSaveOnceAndKeepEveryViewedPage() {
        val buffer = ProgressBuffer()
        var writes=0
        var saved:ProgressBuffer.Entry?=null
        val save:(Int,Int,Float,Int,Set<Int>)->Unit={page,part,offset,count,seen-> writes++;saved=ProgressBuffer.Entry(page,part,offset,count,seen)}
        repeat(2000) { frame -> buffer.record(frame/200,0,(frame%200)/200f,10,setOf(frame/200)) }
        assertEquals(0,writes)
        buffer.flush(save)
        assertEquals(1,writes)
        assertEquals(9,saved!!.page)
        assertEquals(.995f,saved!!.offset,.0001f)
        assertEquals((0..9).toSet(),saved!!.seen)
        buffer.flush(save)
        assertEquals(1,writes)
    }
    @Test fun finalStopFlushKeepsLastPositionEvenWithoutAnIdleFrame() {
        val buffer=ProgressBuffer()
        buffer.record(3,1,.73f,10,setOf(2,3))
        var actual=0f
        buffer.flush { page,part,offset,_,seen -> assertEquals(3,page);assertEquals(1,part);actual=offset;assertEquals(setOf(2,3),seen) }
        assertEquals(.73f,actual,0f)
    }
}
