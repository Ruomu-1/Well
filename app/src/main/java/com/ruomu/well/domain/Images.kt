package com.ruomu.well.domain

import com.ruomu.well.data.AppData
import com.ruomu.well.data.MAX_TASK_IMAGES

/**
 * 图片相关的纯规则。
 *
 * 只放不碰 Android、不碰文件系统的判断：编号格式、张数上限、缩放尺寸、出错后怎么处理、
 * 按天分组的读写与合并。真正的读写文件、压缩、解码在 `data/ImageStore.kt`
 * （要 BitmapFactory，JVM 单测里跑不了）。
 *
 * 归属口径：
 * - 普通任务 / 打卡 / 补卡传的图归**上传当天**（补卡也是上传当天，不是被补的那天）；
 * - 计划中的待办（到期日还没到）在完成的那一刻，图统一归到**完成当天**（见 `moveTaskImagesTo`）；
 * - 每条任务每天最多 20 张；结构是「日期 → 编号列表」，往天不覆盖、不自动删。
 */

/** 单张图片在服务器上的体积上限（和服务端 `MAX_IMAGE_BYTES` 一致，800 KB）。 */
const val MAX_IMAGE_BYTES = 800 * 1024

/** 客户端压缩的目标体积：尽量压到 300 KB 以内（更省流量、上传更快）。 */
const val TARGET_IMAGE_BYTES = 300 * 1024

/** 压缩后最长边（像素）。 */
const val MAX_IMAGE_EDGE = 1280

/** 服务器接受的图片编号：6–64 位字母 / 数字 / `_` / `-`（和服务端 `IMAGE_ID_RE` 一致）。 */
private val IMAGE_ID_RE = Regex("^[A-Za-z0-9_-]{6,64}$")

/** 归属日期键：yyyy-MM-dd（和服务端 `DAY_RE`、`DateUtil.DATE_YYYY_MM_DD` 一致）。 */
private val DAY_KEY_RE = Regex("""\d{4}-\d{2}-\d{2}""")

fun isValidImageId(raw: String): Boolean = IMAGE_ID_RE.matches(raw)

fun isValidImageDay(raw: String): Boolean = DAY_KEY_RE.matches(raw)

/**
 * 从服务器 / 存盘读进来的一份图片编号列表洗一遍：只留格式合法的、去重、最多 20 张。
 * 脏编号留在列表里会让界面反复请求一张永远拿不到的图。
 */
fun sanitizeImageIds(raw: List<String>): List<String> =
    raw.asSequence().filter { isValidImageId(it) }.distinct().take(MAX_TASK_IMAGES).toList()

/**
 * 洗一份「按天分组」的任务图片：日期键必须是 yyyy-MM-dd，每天按 [sanitizeImageIds] 收口
 * （合法、去重、最多 20），空组去掉，按日期升序排好（比较结果稳定，指纹才不会乱跳）。
 */
fun sanitizeDayImages(raw: Map<String, List<String>>): Map<String, List<String>> {
    val out = sortedMapOf<String, List<String>>()
    for ((key, ids) in raw) {
        if (!isValidImageDay(key)) continue
        val clean = sanitizeImageIds(ids)
        if (clean.isEmpty()) continue
        val merged = sanitizeImageIds(out[key].orEmpty() + clean)
        if (merged.isNotEmpty()) out[key] = merged
    }
    return out
}

/** 某一天的图（没有就是空列表）。 */
fun dayImagesOn(dayImages: Map<String, List<String>>, date: String): List<String> =
    dayImages[date].orEmpty()

/** 这条任务所有天加起来的图（按日期升序、去重、保序）：删任务 / 清空 / 迁移本机文件时用。 */
fun allTaskImageIds(dayImages: Map<String, List<String>>): List<String> =
    dayImages.toSortedMap().values.flatten().distinct().filter { isValidImageId(it) }

/** 指定几天的图合在一起（去重、保序）。 */
fun taskImageIds(dayImages: Map<String, List<String>>, dates: Collection<String>): List<String> =
    dates.sorted().flatMap { dayImages[it].orEmpty() }.distinct()

/**
 * 给某一天加一张图：编号不合法 / 日期不对 / 当天已经有了 / 当天已满 20 张都原样返回。
 * 同一张编号如果已经在别的日期下出现（正常导入不会），先摘掉旧引用再挂到新日期，避免同一张图被重复算两次。
 */
fun addTaskImage(
    dayImages: Map<String, List<String>>,
    date: String,
    id: String,
): Map<String, List<String>> {
    if (!isValidImageDay(date) || !isValidImageId(id)) return dayImages
    val cur = dayImages[date].orEmpty()
    if (id in cur || cur.size >= MAX_TASK_IMAGES) return dayImages
    val cleared = dayImages.mapValues { (_, ids) -> ids.filterNot { it == id } }
        .filterValues { it.isNotEmpty() }
    return (cleared + (date to (cur + id))).toSortedMap()
}

/** 从某一天去掉一张图（只动那一天；那天空了就把日期键也去掉）。 */
fun removeTaskImage(
    dayImages: Map<String, List<String>>,
    date: String,
    id: String,
): Map<String, List<String>> {
    val cur = dayImages[date] ?: return dayImages
    if (id !in cur) return dayImages
    val next = cur.filterNot { it == id }
    return if (next.isEmpty()) dayImages - date else dayImages + (date to next)
}

/** 从所有日期里摘掉一批编号（删图 / 清空任务图引用时用）。 */
fun removeTaskImages(
    dayImages: Map<String, List<String>>,
    ids: Collection<String>,
): Map<String, List<String>> {
    if (ids.isEmpty()) return dayImages
    val drop = ids.toSet()
    val out = sortedMapOf<String, List<String>>()
    for ((d, list) in dayImages) {
        val next = list.filterNot { it in drop }
        if (next.isNotEmpty()) out[d] = next
    }
    return out
}

/** 用一份新列表整个替换某一天的图（空列表 = 那天不要图）。 */
fun setDayImages(
    dayImages: Map<String, List<String>>,
    date: String,
    ids: List<String>,
): Map<String, List<String>> {
    if (!isValidImageDay(date)) return dayImages
    val clean = sanitizeImageIds(ids)
    return if (clean.isEmpty()) dayImages - date else (dayImages + (date to clean)).toSortedMap()
}

/**
 * 把这条任务所有天的图统一挪到 [date] 这一天（计划中的待办完成时归到完成当天）。
 * 合并去重、当天最多 20 张；超过 20 张的余数留在原来那天，不悄悄丢用户的图。
 */
fun moveTaskImagesTo(dayImages: Map<String, List<String>>, date: String): Map<String, List<String>> {
    if (!isValidImageDay(date) || dayImages.isEmpty()) return dayImages
    if (dayImages.keys.all { it == date }) return dayImages
    val all = allTaskImageIds(dayImages)
    val fit = all.take(MAX_TASK_IMAGES)
    val fitSet = fit.toSet()
    val out = sortedMapOf<String, List<String>>()
    if (fit.isNotEmpty()) out[date] = fit
    for ((d, ids) in dayImages.toSortedMap()) {
        val rest = ids.filterNot { it in fitSet }
        if (rest.isEmpty()) continue
        out[d] = (out[d].orEmpty() + rest).distinct().take(MAX_TASK_IMAGES)
    }
    return out
}

/**
 * 老数据的 `images` 数组（没按天分组）迁移成按天分组：每张图按 [dateOf] 给出的日期归到当天。
 * dateOf 返回不合法日期时用 [fallbackDay]（默认今天）。同一张图只留一次。
 */
fun legacyImagesToDayImages(
    legacy: List<String>,
    fallbackDay: String,
    dateOf: (String) -> String? = { null },
): Map<String, List<String>> {
    val out = sortedMapOf<String, MutableList<String>>()
    for (id in legacy) {
        if (!isValidImageId(id)) continue
        val raw = dateOf(id)?.trim().orEmpty()
        val day = if (isValidImageDay(raw)) raw else fallbackDay
        if (!isValidImageDay(day)) continue
        val list = out.getOrPut(day) { ArrayList() }
        if (list.size < MAX_TASK_IMAGES && id !in list) list += id
    }
    return out.mapValues { (_, v) -> v.toList() }
}

/**
 * 按最长边等比缩放后的尺寸。原图本来就小就不放大（放大只会糊、还更占体积）。
 * 输入不合法（0 / 负数）返回 0×0，调用方当失败处理。
 */
fun scaledImageSize(w: Int, h: Int, maxEdge: Int = MAX_IMAGE_EDGE): Pair<Int, Int> {
    if (w <= 0 || h <= 0 || maxEdge <= 0) return 0 to 0
    val longest = maxOf(w, h)
    if (longest <= maxEdge) return w to h
    val scale = maxEdge.toDouble() / longest
    return maxOf(1, Math.round(w * scale).toInt()) to maxOf(1, Math.round(h * scale).toInt())
}

/** JPEG 压缩质量阶梯：从 85 往下试，压到 [TARGET_IMAGE_BYTES] 以内就停。 */
val JPEG_QUALITIES: List<Int> = listOf(85, 75, 65, 55, 45, 35)

/**
 * 质量降到最低还超过目标体积时，依次再缩到的最大边长。
 * 最后一个 640 通常远小于 300 KB，真到不了就返回 null（这次导入算失败，不让用户传一张 800KB 的）。
 */
val FALLBACK_IMAGE_EDGES: List<Int> = listOf(1080, 960, 800, 640)

/**
 * 上传图片失败时，这句话是不是「再试也没用」的拒绝（应当把这张图从待传表里去掉，别每轮重传）。
 * 网络类失败（连不上、超时、看不懂回包）不算，保持待传，等下一轮。
 */
fun imageUploadDrop(error: String): Boolean {
    val m = error.trim()
    if (m.isEmpty()) return false
    // 空间满了不是「丢」：用户删掉一些以后还要重传，先判掉（它的文案里也有「最多」这种字样）
    if (imageQuotaFull(m)) return false
    return listOf("太大", "只收 JPG", "格式", "编号已被占用").any { m.contains(it) }
}

/** 上传被「这个账号图片空间满了」拒绝：**不丢**这张图，等用户删掉一些后下一轮再传。 */
fun imageQuotaFull(error: String): Boolean = error.contains("空间满了")

/**
 * 删除图片（服务器那边）失败时，这条错误还要不要留在待删表里。
 * 服务器说「只能删自己的」「不存在」= 本来就不该删 / 已经没了，去掉即可。
 */
fun imageDeleteDrop(error: String): Boolean {
    val m = error.trim()
    if (m.isEmpty()) return false
    return m.contains("只能删自己的") || m.contains("不存在")
}

/**
 * 这个账号名下（本机）所有图片编号：头像 + 各任务各天的图片 + 待上传队列，去重、只留合法编号。
 * 移除账号 / 注销时按它删本机图片文件；清空数据只删任务图片（头像保留），见 [clearableImageIds]。
 */
fun ownedImageIds(data: AppData): List<String> = buildList {
    data.profile?.avatarImage?.let { if (isValidImageId(it)) add(it) }
    data.tasks.forEach { t -> allTaskImageIds(t.dayImages).forEach { add(it) } }
    data.pendingImages.forEach { if (isValidImageId(it)) add(it) }
}.distinct()

/**
 * 清空数据时要删掉的那批图片：任务图 + 待传队列里**不是头像**的（头像保留）。
 * 服务器 `/api/clear` 同一个口径：删 `kind='task'` 的图，留头像。
 */
fun clearableImageIds(data: AppData): List<String> {
    val avatar = data.profile?.avatarImage.orEmpty()
    return ownedImageIds(data).filterNot { it == avatar }
}

/** 删任务 / 改任务时，哪些旧图已经不再被任务引用了（要删本机文件并让服务器也删）。 */
fun orphanImageIds(oldImages: List<String>, newImages: List<String>): List<String> =
    oldImages.filter { it !in newImages }
