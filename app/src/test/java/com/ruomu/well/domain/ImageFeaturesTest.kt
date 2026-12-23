package com.ruomu.well.domain

import com.ruomu.well.data.AppData
import com.ruomu.well.data.MAX_TASK_IMAGES
import com.ruomu.well.data.Partner
import com.ruomu.well.data.Profile
import com.ruomu.well.data.RemoteData
import com.ruomu.well.data.SyncHashes
import com.ruomu.well.data.Task
import com.ruomu.well.data.TaskKind
import com.ruomu.well.data.Wire
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 图片功能的纯函数钉子：
 * 编号 / 日期键格式、每天张数上限、按天加删改挪、老数据迁移、缩放尺寸、出错分类、
 * 本机图片归属（清空 / 注销删哪些），以及按天字段在报文 / 指纹 / 取图 / 头像里有没有带上。
 */
class ImageFeaturesTest {

    private fun taskWithDayImages(
        id: String = "d1",
        dayImages: Map<String, List<String>> = emptyMap(),
    ) = Task(
        id = id,
        title = "跑步 30 分钟",
        kind = TaskKind.DAILY,
        color = "#4f46e5",
        weekdays = emptyList(),
        deadline = null,
        dueDate = null,
        archived = false,
        createdAt = isoAt("2026-12-01", "09:00"),
        dayImages = dayImages,
    )

    // ---------------------------------------------------------------- 纯规则

    @Test
    fun 图片编号只收六到六十四位字母数字下划线连字符() {
        assertTrue(isValidImageId("imgTaskA1"))
        assertTrue(isValidImageId("550e8400-e29b-41d4-a716-446655440000"))
        assertTrue(isValidImageId("A_b-123456"))
        assertFalse(isValidImageId("short"))
        assertFalse(isValidImageId("has space1"))
        assertFalse(isValidImageId("bad/char01"))
        assertFalse(isValidImageId("a".repeat(65)))
    }

    @Test
    fun 日期键只收标准年月日格式() {
        assertTrue(isValidImageDay("2026-12-17"))
        assertTrue(isValidImageDay("2026-01-01"))
        assertFalse(isValidImageDay("2026-1-1"))
        assertFalse(isValidImageDay("2026-12-17 "))
        assertFalse(isValidImageDay("2026/12/17"))
        assertFalse(isValidImageDay("20261217"))
        assertFalse(isValidImageDay(""))
        assertFalse(isValidImageDay("2026-12-17x"))
    }

    @Test
    fun 读进来的图片列表洗掉脏编号去重并截到二十张() {
        val ok = sanitizeImageIds(
            listOf("imgGood01", "bad id", "imgGood01", "imgGood02", "x"),
        )
        assertEquals(listOf("imgGood01", "imgGood02"), ok)

        val many = (1..25).map { "img%05d".format(it) }
        val capped = sanitizeImageIds(many)
        assertEquals(MAX_TASK_IMAGES, capped.size)
        assertEquals(many.take(MAX_TASK_IMAGES), capped)
    }

    @Test
    fun 按天分组洗掉坏日期坏编号去重截满_空组去掉并按日期升序() {
        val many = (1..22).map { "img%05d".format(it) }
        val clean = sanitizeDayImages(
            mapOf(
                "2026-12-18" to listOf("imgC00001", "bad id", "imgC00001"),
                "2026-12-16" to listOf("imgA00001", "imgA00002"),
                "2026/12/16" to listOf("imgBadDay1"),
                "2026-12-17" to listOf("bad id"),
                "2026-12-19" to many,
            ),
        )
        assertEquals(
            listOf("2026-12-16", "2026-12-18", "2026-12-19"),
            clean.keys.toList(),
        )
        assertEquals(listOf("imgA00001", "imgA00002"), clean["2026-12-16"])
        assertEquals(listOf("imgC00001"), clean["2026-12-18"])
        assertEquals(MAX_TASK_IMAGES, clean["2026-12-19"]!!.size)
        assertEquals(emptyMap<String, List<String>>(), sanitizeDayImages(emptyMap()))
    }

    @Test
    fun 某天加图_不合法重复满了都不变_不同天各算各的() {
        val start = mapOf("2026-12-16" to listOf("imgA0001"))
        assertEquals(
            mapOf("2026-12-16" to listOf("imgA0001"), "2026-12-17" to listOf("imgB0001")),
            addTaskImage(start, "2026-12-17", "imgB0001"),
        )
        // 同一天重复 / 编号不合法 / 日期不合法：原样返回
        assertEquals(start, addTaskImage(start, "2026-12-16", "imgA0001"))
        assertEquals(start, addTaskImage(start, "2026-12-16", "不合法"))
        assertEquals(start, addTaskImage(start, "2026-12-1", "imgB0001"))
        // 当天满 20 张不加，但另一天照样能加
        val fullDay = (1..MAX_TASK_IMAGES).map { "imgFull%02d".format(it) }
        val full = mapOf("2026-12-16" to fullDay)
        assertEquals(full, addTaskImage(full, "2026-12-16", "imgExtra01"))
        assertEquals(
            mapOf("2026-12-16" to fullDay, "2026-12-17" to listOf("imgExtra01")),
            addTaskImage(full, "2026-12-17", "imgExtra01"),
        )
        // 同一编号若已在别天出现，先摘掉旧引用再挂新天（不会同图算两天）
        val moved = addTaskImage(start, "2026-12-17", "imgA0001")
        assertEquals(mapOf("2026-12-17" to listOf("imgA0001")), moved)
    }

    @Test
    fun 某天删图只动那天_那天空了日期键也去掉() {
        val start = mapOf(
            "2026-12-16" to listOf("imgA0001", "imgA0002"),
            "2026-12-17" to listOf("imgB0001"),
        )
        assertEquals(
            mapOf("2026-12-16" to listOf("imgA0001"), "2026-12-17" to listOf("imgB0001")),
            removeTaskImage(start, "2026-12-16", "imgA0002"),
        )
        assertEquals(
            mapOf("2026-12-16" to listOf("imgA0001", "imgA0002")),
            removeTaskImage(start, "2026-12-17", "imgB0001"),
        )
        // 那天没有这张 / 那天本来就没图：不变
        assertEquals(start, removeTaskImage(start, "2026-12-16", "imgB0001"))
        assertEquals(start, removeTaskImage(start, "2026-12-18", "imgA0001"))
    }

    @Test
    fun 替换某天整组图不影响往天_空列表等于删掉那天() {
        val start = mapOf(
            "2026-12-16" to listOf("imgA0001"),
            "2026-12-17" to listOf("imgB0001", "imgB0002"),
        )
        assertEquals(
            mapOf("2026-12-16" to listOf("imgA0001"), "2026-12-17" to listOf("imgB0003")),
            setDayImages(start, "2026-12-17", listOf("imgB0003", "bad id", "imgB0003")),
        )
        assertEquals(
            mapOf("2026-12-16" to listOf("imgA0001")),
            setDayImages(start, "2026-12-17", emptyList()),
        )
        // 日期不合法不改；新的一天也能整组写入
        assertEquals(start, setDayImages(start, "2026-12-17x", listOf("imgB0003")))
        assertEquals(
            start + ("2026-12-18" to listOf("imgC0001")),
            setDayImages(start, "2026-12-18", listOf("imgC0001")),
        )
    }

    @Test
    fun 从所有天里摘掉一批编号_空组一起清掉() {
        val start = mapOf(
            "2026-12-16" to listOf("imgA0001", "imgA0002"),
            "2026-12-17" to listOf("imgA0002", "imgB0001"),
            "2026-12-18" to listOf("imgC0001"),
        )
        assertEquals(
            mapOf(
                "2026-12-16" to listOf("imgA0001"),
                "2026-12-17" to listOf("imgB0001"),
                "2026-12-18" to listOf("imgC0001"),
            ),
            removeTaskImages(start, listOf("imgA0002")),
        )
        assertEquals(
            mapOf("2026-12-18" to listOf("imgC0001")),
            removeTaskImages(start, listOf("imgA0001", "imgA0002", "imgB0001")),
        )
        assertEquals(start, removeTaskImages(start, emptyList()))
        assertEquals(listOf("imgA0001", "imgA0002", "imgB0001", "imgC0001"), allTaskImageIds(start))
        assertEquals(
            listOf("imgA0001", "imgA0002", "imgB0001"),
            taskImageIds(start, listOf("2026-12-17", "2026-12-16")),
        )
    }

    @Test
    fun 计划待办完成时_各天的图统一挪到完成当天() {
        val start = mapOf(
            "2026-12-15" to listOf("imgA0001"),
            "2026-12-16" to listOf("imgA0002", "imgA0001"),
            "2026-12-18" to listOf("imgB0001"),
        )
        assertEquals(
            mapOf("2026-12-17" to listOf("imgA0001", "imgA0002", "imgB0001")),
            moveTaskImagesTo(start, "2026-12-17"),
        )
        // 已经全在完成当天：原样返回
        val same = mapOf("2026-12-17" to listOf("imgA0001", "imgA0002"))
        assertEquals(same, moveTaskImagesTo(same, "2026-12-17"))
        // 空 / 日期不合法：原样返回
        assertEquals(emptyMap<String, List<String>>(), moveTaskImagesTo(emptyMap(), "2026-12-17"))
        assertEquals(start, moveTaskImagesTo(start, "2026-12-17x"))

        // 合计超过 20 张：完成当天只收前 20（按日期升序、去重），余数留在原来那天
        val big = mapOf(
            "2026-12-15" to (1..12).map { "imgDay15%02d".format(it) },
            "2026-12-16" to (1..12).map { "imgDay16%02d".format(it) },
        )
        val moved = moveTaskImagesTo(big, "2026-12-17")
        assertEquals(MAX_TASK_IMAGES, moved["2026-12-17"]!!.size)
        assertEquals("imgDay1501", moved["2026-12-17"]!!.first())
        assertEquals("imgDay1608", moved["2026-12-17"]!!.last())
        assertEquals((9..12).map { "imgDay16%02d".format(it) }, moved["2026-12-16"])
        assertEquals(null, moved["2026-12-15"])
        assertEquals(24, allTaskImageIds(moved).size)
    }

    @Test
    fun 老数据images数组按保存日期迁移到按天_缺日期归迁移当天() {
        val legacy = listOf("imgA0001", "imgA0002", "imgA0003", "imgA0004", "bad id")
        val migrated = legacyImagesToDayImages(legacy, "2026-12-17") { id ->
            when (id) {
                "imgA0002" -> "2026-12-15"
                "imgA0004" -> "不是日期"
                else -> null
            }
        }
        assertEquals(
            mapOf(
                "2026-12-15" to listOf("imgA0002"),
                "2026-12-17" to listOf("imgA0001", "imgA0003", "imgA0004"),
            ),
            migrated,
        )
        assertEquals(emptyMap<String, List<String>>(), legacyImagesToDayImages(listOf("bad id"), "2026-12-17"))
        // 迁回来的每天最多 20 张，多余的不会塞爆那一天
        val many = (1..25).map { "img%05d".format(it) }
        val capped = legacyImagesToDayImages(many, "2026-12-17")
        assertEquals(MAX_TASK_IMAGES, capped["2026-12-17"]!!.size)
    }

    @Test
    fun 缩放按最长边等比_小图不放大_坏尺寸返回零() {
        assertEquals(1280 to 960, scaledImageSize(4000, 3000))
        assertEquals(960 to 1280, scaledImageSize(3000, 4000))
        assertEquals(800 to 600, scaledImageSize(800, 600))
        assertEquals(1280 to 1280, scaledImageSize(2000, 2000))
        assertEquals(0 to 0, scaledImageSize(0, 500))
        assertEquals(0 to 0, scaledImageSize(500, -1))
    }

    @Test
    fun 上传失败分类_拒绝去重_空间满保留_网络失败重试() {
        assertTrue(imageUploadDrop("单张图片太大了（最多 800KB）"))
        assertTrue(imageUploadDrop("图片格式不支持，只收 JPG"))
        assertTrue(imageUploadDrop("图片编号已被占用"))
        assertFalse(imageUploadDrop("连不上服务器：检查网络"))

        assertTrue(imageQuotaFull("图片空间满了（每个账号最多 60MB，任务图片只保留最近 3 天）：先删掉一些再传"))
        assertFalse(imageQuotaFull("连不上服务器：检查网络"))
        // 「空间满了」不能被当成「丢掉」：用户删掉一些以后还要重传
        assertFalse(imageUploadDrop("图片空间满了（每个账号最多 60MB）：先删掉一些再传"))

        assertTrue(imageDeleteDrop("只能删自己的图片"))
        assertTrue(imageDeleteDrop("这张图片不存在或已经过期"))
        assertFalse(imageDeleteDrop("服务器没响应（超时了）"))
    }

    @Test
    fun 清空数据只删任务图和待传非头像_头像保留_注销时全部删() {
        val d = AppData(
            profile = Profile(avatarImage = "imgAvatar1"),
            tasks = listOf(
                taskWithDayImages(
                    "d1",
                    mapOf("2026-12-16" to listOf("imgTask01", "imgTask02"), "2026-12-17" to listOf("imgTask04")),
                ),
                taskWithDayImages("d2", mapOf("2026-12-17" to listOf("imgTask02", "imgTask03"))),
            ),
            pendingImages = listOf("imgTask03", "imgPend01", "imgPend01"),
        )
        val owned = ownedImageIds(d)
        assertEquals(
            listOf("imgAvatar1", "imgTask01", "imgTask02", "imgTask04", "imgTask03", "imgPend01"),
            owned,
        )
        // 清空数据：任务图（不管哪天）+ 待传队列里的非头像都删，头像照留（和服务器 /api/clear 一致）
        assertEquals(
            listOf("imgTask01", "imgTask02", "imgTask04", "imgTask03", "imgPend01"),
            clearableImageIds(d),
        )
        assertEquals(emptyList<String>(), clearableImageIds(AppData(profile = Profile(avatarImage = "imgAvatar1"))))
    }

    @Test
    fun 任务改图时只有被移掉的旧图算孤儿() {
        assertEquals(listOf("imgOld01"), orphanImageIds(listOf("imgOld01", "imgKeep02"), listOf("imgKeep02", "imgNew03")))
        assertEquals(emptyList<String>(), orphanImageIds(listOf("imgA0001"), listOf("imgA0001")))
    }

    // ---------------------------------------------------------------- 报文与指纹

    @Test
    fun 任务报文带上按天图片字段_旧服务端可不发这个字段() {
        val t = Wire.task(
            taskWithDayImages(
                dayImages = mapOf(
                    "2026-12-17" to listOf("imgTask03"),
                    "2026-12-16" to listOf("imgTask01", "imgTask02"),
                ),
            ),
        )
        assertTrue(t, t.contains("\"dayImages\":{\"2026-12-16\":[\"imgTask01\",\"imgTask02\"],\"2026-12-17\":[\"imgTask03\"]}"))
        assertTrue(t, t.contains("\"id\":\"d1\""))
        // 日期按升序发，指纹 / 比较才稳定
        assertTrue(t, t.indexOf("2026-12-16") < t.indexOf("2026-12-17"))

        val empty = Wire.task(taskWithDayImages())
        assertTrue(empty, empty.contains("\"dayImages\":{}"))
        // 确认对面是旧服务端（4）时就不发新字段
        assertFalse(Wire.task(taskWithDayImages(dayImages = mapOf("2026-12-17" to listOf("imgTask01"))), includeDayImages = false).contains("dayImages"))

        // syncBody：对面版本 4 不发 dayImages；5 或还不知道（0）才发
        fun body(ver: Int): String = Wire.syncBody(
            data = AppData(
                profile = Profile(id = "u1", code = "K7M2QP4X"),
                token = "tok-9",
                serverApiVersion = ver,
                tasks = listOf(taskWithDayImages(dayImages = mapOf("2026-12-17" to listOf("imgTask01")))),
            ),
            settle = "23:00",
            todayPoints = 0.0,
            totalPoints = 0.0,
            today = "2026-12-17",
            nowHm = "09:00",
            tzMinutes = 480,
            hashes = SyncHashes("h1", "h2", "h3"),
        )
        assertFalse(body(4).contains("dayImages"))
        assertTrue(body(5).contains("\"dayImages\":{\"2026-12-17\":[\"imgTask01\"]}"))
        assertTrue(body(0).contains("\"dayImages\":{\"2026-12-17\":[\"imgTask01\"]}"))
    }

    @Test
    fun 任务报文和身份报文带上头像字段() {
        val me = Wire.me(
            AppData(profile = Profile("我", "23:00", false, id = "u1", code = "K7M2QP4X", avatarImage = "imgAvatar1")),
            "23:00",
            0.0,
            0.0,
        )
        assertTrue(me, me.contains("\"avatarImage\":\"imgAvatar1\""))
    }

    @Test
    fun 三个图片接口的报文都带通行证_取图带今天和时区() {
        val d = AppData(profile = Profile(id = "u1", code = "K7M2QP4X"), token = "tok-9")
        val up = Wire.imageUploadBody(d, "imgTask01", "task", "QUJD")
        assertTrue(up, up.contains("\"token\":\"tok-9\""))
        assertTrue(up, up.contains("\"id\":\"imgTask01\""))
        assertTrue(up, up.contains("\"kind\":\"task\""))
        assertTrue(up, up.contains("\"data\":\"QUJD\""))

        val get = Wire.imageGetBody(d, "imgTask01", today = "2026-12-17", tz = 480)
        assertTrue(get, get.contains("\"token\":\"tok-9\""))
        assertTrue(get, get.contains("\"id\":\"imgTask01\""))
        assertTrue(get, get.contains("\"today\":\"2026-12-17\""))
        assertTrue(get, get.contains("\"tz\":480"))

        assertTrue(Wire.imageDeleteBody(d, "imgTask01"), Wire.imageDeleteBody(d, "imgTask01").contains("\"token\":\"tok-9\""))
    }

    @Test
    fun 任务按天加图删图挪图都会让同步指纹变化() {
        val none = SyncHash.ofTasks(listOf(taskWithDayImages()))
        val one = SyncHash.ofTasks(listOf(taskWithDayImages(dayImages = mapOf("2026-12-17" to listOf("imgTask01")))))
        val two = SyncHash.ofTasks(listOf(taskWithDayImages(dayImages = mapOf("2026-12-17" to listOf("imgTask01", "imgTask02")))))
        val otherDay = SyncHash.ofTasks(listOf(taskWithDayImages(dayImages = mapOf("2026-12-16" to listOf("imgTask01")))))
        assertNotEquals(none, one)
        assertNotEquals(one, two)
        assertNotEquals(one, otherDay)
        assertEquals(one, SyncHash.ofTasks(listOf(taskWithDayImages(dayImages = mapOf("2026-12-17" to listOf("imgTask01"))))))
        // 日期顺序不同但内容一样：指纹相同（按日期排好再拼）
        val a = taskWithDayImages(
            dayImages = linkedMapOf(
                "2026-12-17" to listOf("imgTask02"),
                "2026-12-16" to listOf("imgTask01"),
            ),
        )
        val b = taskWithDayImages(
            dayImages = mapOf(
                "2026-12-16" to listOf("imgTask01"),
                "2026-12-17" to listOf("imgTask02"),
            ),
        )
        assertEquals(SyncHash.ofTasks(listOf(a)), SyncHash.ofTasks(listOf(b)))
    }

    // ---------------------------------------------------------------- 账号索引 / 恢复 / 排行

    @Test
    fun 账号索引和slotOf里带上头像照片编号() {
        val json = accountsToJson(
            listOf(AccountSlot(id = "a", code = "AB12CD34", nickname = "小王", avatarImage = "imgSlot01")),
        )
        assertTrue(json, json.contains("\"avatarImage\":\"imgSlot01\""))
        val slot = slotOf(
            id = "a", code = "AB12CD34", nickname = "小王", avatarColor = "", avatarEmoji = "",
            lastUsedAt = 1L, avatarImage = "imgSlot02",
        )
        assertEquals("imgSlot02", slot.avatarImage)
        // 老调用（不传头像照片）默认空串，不影响老数据
        assertEquals("", slotOf("a", "", "", "", "", 0L).avatarImage)
    }

    @Test
    fun 恢复身份时服务器带回头像照片编号_服务器为空则保留本机() {
        val local = AppData(profile = Profile("本机的我", "22:00", true, id = "u1", code = "AAAA2222"))
        val got = mergeRemote(local, RemoteData(id = "u1", code = "AAAA2222", avatarImage = "imgRemote1"))
        assertEquals("imgRemote1", got.profile?.avatarImage)

        val kept = mergeRemote(
            local.copy(profile = local.profile?.copy(avatarImage = "imgLocal1")),
            RemoteData(id = "u1", code = "AAAA2222", avatarImage = ""),
        )
        assertEquals("imgLocal1", kept.profile?.avatarImage)
    }

    @Test
    fun 今日排行带上伙伴和我的头像照片编号() {
        val rows = todayRanking(
            meName = "我",
            meColor = "#4f46e5",
            mePercent = 50,
            meStreak = 2,
            mePoints = 3.0,
            partners = listOf(Partner(id = "p1", nickname = "小王", avatarImage = "imgPartner1")),
            meAvatarImage = "imgMe0001",
        )
        assertEquals("imgPartner1", rows.first { it.id == "p1" }.avatarImage)
        assertEquals("imgMe0001", rows.first { it.me }.avatarImage)
    }
}
