package com.ruomu.well.domain

import com.ruomu.well.data.AppData
import com.ruomu.well.data.CheckIn
import com.ruomu.well.data.PointMiss
import com.ruomu.well.data.Profile
import com.ruomu.well.data.MAX_CHECKIN_TOMBSTONES
import com.ruomu.well.data.RemoteData
import com.ruomu.well.data.Task
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 恢复身份时的合并规则：按 id 取并集、同 id 以本地为准、减分起点取更早。
 * 这几条决定了「换手机之后会不会丢记录」，必须有确定性的单测。
 */
class MergeTest {

    private val localTask = dailyTask(id = "d1", createdAt = isoAt("2026-11-01", "09:00"))
    private val localData = AppData(
        profile = Profile("本机的我", "22:00", true, id = "u1", code = "AAAA2222", phone = "13800001111"),
        tasks = listOf(localTask),
        checkIns = listOf(checkIn(taskId = "d1", date = "2026-12-01")),
        misses = listOf(miss("m1", "d1", "2026-11-30")),
        pointsSince = "2026-11-25",
        token = "tok-1",
    )

    @Test
    fun 本地空_服务器整份接收() {
        val remote = RemoteData(
            id = "u2",
            code = "BBBB3333",
            nickname = "服务器上的我",
            phone = "13900002222",
            tasks = listOf(dailyTask(id = "r1"), dailyTask(id = "r2")),
            checkIns = listOf(checkIn(taskId = "r1", date = "2026-12-01")),
            misses = listOf(miss("rm1", "r1", "2026-11-29")),
            pointsSince = "2026-11-20",
        )
        val out = mergeRemote(AppData(), remote)
        assertEquals(listOf("r1", "r2"), out.tasks.map { it.id })
        assertEquals(1, out.checkIns.size)
        assertEquals(1, out.misses.size)
        assertEquals("u2", out.profile?.id)
        assertEquals("BBBB3333", out.profile?.code)
        assertEquals("服务器上的我", out.profile?.nickname)
        assertEquals("2026-11-20", out.pointsSince)
    }

    @Test
    fun 同一个id_保留本地这份() {
        val remote = localData.copy(
            tasks = listOf(
                localTask.copy(title = "服务器改过的名字"),
                dailyTask(id = "r2"),
            ),
        ).let {
            RemoteData(
                id = "u1",
                code = "AAAA2222",
                nickname = "服务器上的我",
                tasks = it.tasks,
            )
        }
        val out = mergeRemote(localData, remote)
        assertEquals(listOf("d1", "r2"), out.tasks.map { it.id })
        assertEquals("跑步 30 分钟", out.tasks.first { it.id == "d1" }.title)
    }

    @Test
    fun 服务器有我本地没有的_补进来不删本地() {
        val remote = RemoteData(
            id = "u1",
            code = "AAAA2222",
            tasks = listOf(dailyTask(id = "r1"), dailyTask(id = "r2")),
            checkIns = listOf(checkIn(taskId = "d1", date = "2026-12-02")),
        )
        val out = mergeRemote(localData, remote)
        assertEquals(listOf("d1", "r1", "r2"), out.tasks.map { it.id })
        assertEquals(2, out.checkIns.size)
        // 本地那条 12-01 还在
        assertTrue(out.checkIns.any { it.date == "2026-12-01" })
    }

    @Test
    fun 减分起点取更早的那天() {
        val remote = RemoteData(id = "u1", code = "AAAA2222", pointsSince = "2026-11-01")
        assertEquals("2026-11-01", mergeRemote(localData, remote).pointsSince)
        // 反过来：服务器更晚，仍用本地更早的
        val later = RemoteData(id = "u1", code = "AAAA2222", pointsSince = "2026-12-02")
        assertEquals("2026-11-25", mergeRemote(localData, later).pointsSince)
        // 一边为空就用另一边
        assertEquals("2026-12-02", mergeRemote(localData.copy(pointsSince = ""), later).pointsSince)
        assertEquals("2026-11-25", mergeRemote(localData, RemoteData()).pointsSince)
    }

    @Test
    fun 换的是另一个身份_身份信息以服务器为准() {
        val remote = RemoteData(
            id = "u2",
            code = "BBBB3333",
            nickname = "另一个我",
            phone = "13900002222",
        )
        val out = mergeRemote(localData, remote)
        assertEquals("u2", out.profile?.id)
        assertEquals("BBBB3333", out.profile?.code)
        assertEquals("另一个我", out.profile?.nickname)
        assertEquals("13900002222", out.profile?.phone)
    }

    @Test
    fun 同一个身份_昵称保留本地改过的() {
        val remote = RemoteData(id = "u1", code = "AAAA2222", nickname = "服务器旧名字")
        assertEquals("本机的我", mergeRemote(localData, remote).profile?.nickname)
    }

    @Test
    fun 合并不会动本地密码散列() {
        val local = localData.copy(profile = localData.profile?.copy(password = "v2.1.aa.bb"))
        val remote = RemoteData(id = "u1", code = "AAAA2222")
        assertEquals("v2.1.aa.bb", mergeRemote(local, remote).profile?.password)
    }

    @Test
    fun 合并不会动通行证() {
        val remote = RemoteData(id = "u1", code = "AAAA2222")
        assertEquals("tok-1", mergeRemote(localData, remote).token)
    }

    @Test
    fun 打卡按id去重_同一条不会变成两条() {
        val same = checkIn(taskId = "d1", date = "2026-12-01")
        val remote = RemoteData(id = "u1", code = "AAAA2222", checkIns = listOf(same, same))
        assertEquals(1, mergeRemote(localData, remote).checkIns.size)
    }

    @Test
    fun 没有id的坏记录全部保留_不互相覆盖() {
        val a = Task(id = "", title = "坏数据 A", kind = com.ruomu.well.data.TaskKind.DAILY, color = "#000", createdAt = "")
        val b = Task(id = "", title = "坏数据 B", kind = com.ruomu.well.data.TaskKind.DAILY, color = "#000", createdAt = "")
        val out = mergeRemote(AppData(tasks = listOf(a)), RemoteData(tasks = listOf(b)))
        assertEquals(listOf("坏数据 A", "坏数据 B"), out.tasks.map { it.title })
    }

    @Test
    fun unionById_本地优先且保持顺序() {
        val local = listOf("a", "b")
        val remote = listOf("b", "c")
        assertEquals(listOf("a", "b", "c"), unionById(local, remote) { it })
    }

    @Test
    fun 更早日期_空值不参与比较() {
        assertEquals("2026-11-01", earlierDate("2026-11-01", "2026-11-05", "2026-12-03"))
        assertEquals("2026-11-05", earlierDate("", "2026-11-05", "2026-12-03"))
        assertEquals("2026-11-01", earlierDate("2026-11-01", "", "2026-12-03"))
        assertEquals("2026-12-03", earlierDate("", "", "2026-12-03"))
        assertNotEquals("2026-01-01", earlierDate("2026-11-01", "", "2026-12-03"))
    }

    @Test
    fun 合并结果里本机的活儿和远端带回来的都在() {
        // 原来断言的是「AppData.tasks 是 val，所以没被改」——类型系统保证的事，测了也不会红。
        // 换成真正会出错的地方：两边的任务都要落到结果里，不能一方覆盖另一方。
        val local = localData.copy(tasks = listOf(dailyTask(id = "l1")))
        val merged = mergeRemote(local, RemoteData(id = "u1", tasks = listOf(dailyTask(id = "r1"))))
        val ids = merged.tasks.map { it.id }.toSet()
        assertTrue(ids.contains("l1"))
        assertTrue(ids.contains("r1"))
        // 原对象保持原样（这一条仍然有意义：合并不能就地改入参）
        assertEquals(listOf("l1"), local.tasks.map { it.id })
    }

    @Test
    fun 删除墓碑会滤掉并集里的那条打卡() {
        val local = AppData(
            checkIns = listOf(checkIn(taskId = "d1", date = "2026-12-01")),
            deletedCheckIns = listOf("d1@2026-12-01"),
        )
        val remote = RemoteData(
            id = "u1",
            checkIns = listOf(
                checkIn(taskId = "d1", date = "2026-12-01"),
                checkIn(taskId = "d1", date = "2026-12-02"),
            ),
        )
        val out = mergeRemote(local, remote)
        assertEquals(listOf("d1@2026-12-02"), out.checkIns.map { it.id })
        assertEquals(listOf("d1@2026-12-01"), out.deletedCheckIns)
    }

    @Test
    fun 服务器带回来的墓碑也生效_并且和本地墓碑合并去重() {
        val local = AppData(deletedCheckIns = listOf("gone@2026-12-01"))
        val remote = RemoteData(
            id = "u1",
            checkIns = listOf(
                checkIn(taskId = "gone", date = "2026-12-01"),
                checkIn(taskId = "keep", date = "2026-12-02"),
            ),
            deletedCheckIns = listOf("gone@2026-12-01", "other@2026-12-03"),
        )
        val out = mergeRemote(local, remote)
        assertEquals(listOf("keep@2026-12-02"), out.checkIns.map { it.id })
        assertEquals(listOf("gone@2026-12-01", "other@2026-12-03"), out.deletedCheckIns)
    }

    @Test
    fun 墓碑超过上限只留最近五千条() {
        val many = (0 until 5100).map { "t$it@2026-12-01" }
        val out = mergeRemote(AppData(deletedCheckIns = many), RemoteData(id = "u1"))
        assertEquals(MAX_CHECKIN_TOMBSTONES, out.deletedCheckIns.size)
        assertEquals(5000, out.deletedCheckIns.size)
        assertEquals("t100@2026-12-01", out.deletedCheckIns.first())
        assertEquals("t5099@2026-12-01", out.deletedCheckIns.last())
    }

    @Test
    fun 没有墓碑时合并结果和以前一样() {
        val out = mergeRemote(localData, RemoteData(id = "u1", checkIns = listOf(checkIn(taskId = "d1", date = "2026-12-02"))))
        assertEquals(2, out.checkIns.size)
        assertTrue(out.deletedCheckIns.isEmpty())
    }
}
