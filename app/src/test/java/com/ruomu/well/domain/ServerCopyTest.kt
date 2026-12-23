package com.ruomu.well.domain

import com.ruomu.well.data.AppData
import com.ruomu.well.data.ServerCopy
import com.ruomu.well.data.SyncPayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 「我的 → 数据」明细顶部的本机 / 服务器对照。
 *
 * 这块的目的就是不再说假话：几种「看不到 / 对不上」的状态必须各说各的，
 * 而且同步成功的快照要连同时间一起进 AppData，不能只改内存不落盘。
 */
class ServerCopyTest {

    private val snap = ServerCopy(tasks = 2, checkIns = 3, pointsToday = 1.5, pointsTotal = 9.0, partners = 1)

    @Test
    fun 合并同步回包时带上服务器份量与本次同步时间() {
        val payload = SyncPayload(
            token = "tok",
            serverTime = "2026-12-16T10:31:00.000",
            serverCopy = snap,
        )
        val merged = mergeSync(AppData(), payload)
        assertEquals(snap, merged.serverCopy?.copy(at = ""))
        assertEquals("2026-12-16T10:31:00.000", merged.serverCopy?.at)
    }

    @Test
    fun 老服务器没回serverCopy时清空旧快照_不沿用冒充() {
        val oldData = AppData(serverCopy = snap.copy(at = "2026-12-15T09:00:00.000"))
        val merged = mergeSync(oldData, SyncPayload(token = "tok", serverTime = "2026-12-16T10:31:00.000"))
        assertNull(merged.serverCopy)
    }

    @Test
    fun 没服务器或没身份时说清是哪种没有() {
        assertEquals("未配置服务器", serverCopyStatus(false, true, SyncState.OFF, null, false, "").text)
        assertEquals("还没登录身份", serverCopyStatus(true, false, SyncState.OFF, null, false, "").text)
    }

    @Test
    fun 还没有快照时按同步状态分别说_不能一律写已同步() {
        val offline = serverCopyStatus(true, true, SyncState.ERROR, null, false, "")
        assertEquals("连不上服务器", offline.text)
        assertEquals(ServerCopyTone.WARN, offline.tone)
        assertEquals("正在同步…", serverCopyStatus(true, true, SyncState.SYNCING, null, false, "").text)
        assertEquals(
            "服务器版本较老，看不到条数",
            serverCopyStatus(true, true, SyncState.OK, null, false, "").text,
        )
        assertEquals("还没同步过", serverCopyStatus(true, true, SyncState.OFF, null, false, "").text)
    }

    @Test
    fun 有快照时区分已同步_本机有改动_连不上() {
        val ok = serverCopyStatus(true, true, SyncState.OK, snap, same = true, timeLabel = "10:31")
        assertEquals("10:31 已同步", ok.text)
        assertEquals(ServerCopyTone.OK, ok.tone)

        assertEquals(
            "本机有改动，还没同步",
            serverCopyStatus(true, true, SyncState.OK, snap, same = false, timeLabel = "10:31").text,
        )
        val off = serverCopyStatus(true, true, SyncState.ERROR, snap, same = true, timeLabel = "10:31")
        assertEquals("连不上服务器 · 上次 10:31", off.text)
        assertEquals(ServerCopyTone.WARN, off.tone)
        assertEquals("已同步", serverCopyStatus(true, true, SyncState.OK, snap, same = true, timeLabel = "").text)
    }

    @Test
    fun 同步时间今天只写时分_不是今天就带日期() {
        assertEquals("10:31", serverCopyTimeLabel("2026-12-16T10:31:00.000", today = "2026-12-16"))
        assertEquals("12/15 10:31", serverCopyTimeLabel("2026-12-15T10:31:00.000", today = "2026-12-16"))
        assertEquals("", serverCopyTimeLabel("", today = "2026-12-16"))
        assertEquals("", serverCopyTimeLabel(null, today = "2026-12-16"))
    }
}
