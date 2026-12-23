package com.ruomu.well.data

import android.content.Context
import android.content.SharedPreferences
import com.ruomu.well.domain.AccountSlot
import com.ruomu.well.domain.GLASS_BG_CUSTOM_DEFAULT
import com.ruomu.well.domain.GLASS_BG_DEFAULT
import com.ruomu.well.domain.GLASS_STRENGTH_DEFAULT
import com.ruomu.well.domain.GLASS_STRENGTH_MAX
import com.ruomu.well.domain.GLASS_STRENGTH_MIN
import com.ruomu.well.domain.normalizeGlassBgId
import com.ruomu.well.domain.normalizeGlassCustom
import com.ruomu.well.domain.accountsToJson
import com.ruomu.well.domain.dropAccount
import com.ruomu.well.domain.markNeedLoginIn
import com.ruomu.well.domain.ownedImageIds
import com.ruomu.well.domain.legacyImagesToDayImages
import com.ruomu.well.domain.sanitizeDayImages
import com.ruomu.well.domain.sanitizeImageIds
import com.ruomu.well.domain.todayStr
import com.ruomu.well.domain.slotOf
import com.ruomu.well.domain.upsertAccount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * 存储层：SharedPreferences 里存一条 JSON（文件名 well，key data）。
 *
 * 为什么不引 Room / 三方 JSON：阶段 1 数据量小、字段还在演进，
 * 全量读写最省事；而且这份 JSON 后面可以直接当同步载荷发给服务器。
 * toJson / fromJson 是纯函数（不碰 Context），字段增删时只需改这两个函数。
 */
/**
 * 读盘结果。**必须把「从没存过」和「有但不认识」分开**：
 * 两者都返回 null 的话，损坏的数据会被当成首次启动，紧接着被空白覆盖，原数据就没了。
 */
sealed interface LoadOutcome<out T> {
    /** 读到了、也认出来了 */
    data class Ok<T>(val value: T) : LoadOutcome<T>
    /** 这个键上什么都没有（第一次装、或者确实没存过） */
    object Empty : LoadOutcome<Nothing>
    /** 有这个键，但解析不出来（截断、乱码）——要留着原文，能救多少算多少 */
    data class Broken(val raw: String) : LoadOutcome<Nothing>
}

/**
 * 纯函数：把「原始字符串 + 解析器」判成三种结果。
 * 抽出来是为了能在 JVM 单测里覆盖（真解析要 org.json，本地测试环境里是桩）。
 */
internal fun <T> loadOutcome(raw: String?, parse: (String) -> T?): LoadOutcome<T> {
    if (raw.isNullOrBlank()) return LoadOutcome.Empty
    val parsed = runCatching { parse(raw) }.getOrNull() ?: return LoadOutcome.Broken(raw)
    return LoadOutcome.Ok(parsed)
}

/**
 * 当前这版服务政策的版本号。
 *
 * 当前是第 1 版。
 * 之后政策正文有实质改动（不只是改错字）就把这个数加一：老用户下次打开会重新看到同意框，
 * 这样第十章「重大变化会在 App 内提示」才是真的。
 */
const val PRIVACY_VERSION = 1

/**
 * 界面停在哪：哪个 tab、正在跟谁聊天、聊天框里没发出去的字。
 *
 * 单独存一份的理由是「进程被系统回收之后还能回到原处」。一开始只用 `rememberSaveable`，
 * Android 10 真机上实测不生效：杀掉进程再从最近任务回来，页面回到今日页、草稿也没了。
 * 这套东西不涉及业务数据，所以不进 `data` 那份大 JSON —— 那个每 5 秒可能重写一次。
 */
data class UiState(
    val tab: Int = 0,
    val chat: String = "",
    val draft: String = "",
    /** 这份状态属于哪个账号。切过账号就作废，避免把 A 的聊天对象和草稿带进 B。 */
    val account: String = "",
)

object WellStore {

    private const val PREFS_NAME = "well"
    private const val KEY_DATA = "data"

    /**
     * 多账号：一台手机可以放过好几个账号，每个账号各存一份，互不合并。
     *
     * - [KEY_CURRENT] 当前账号编号（空串 = 还没登录，在登录页）；
     * - [KEY_ACCOUNTS] 账号索引，只有昵称/身份码/头像这些列表上要显示的东西；
     * - `acct_<id>` 每个账号的完整数据；
     * - [KEY_DATA] **始终是当前账号那份的镜像**，所以几百处读 `load()` 的代码一行不用改。
     */
    private const val KEY_CURRENT = "current"
    private const val KEY_ACCOUNTS = "accounts"
    private const val ACCT_PREFIX = "acct_"
    /** 有没有同意过隐私政策（旧键，只用来兼容已经从老版本升上来的用户）。 */
    private const val KEY_PRIVACY = "privacyAgreed"
    /** 同意的是哪一版政策。政策改了就要重新问一次，不然「重大变化会提示」这句是空话。 */
    private const val KEY_PRIVACY_VERSION = "privacyVersion"
    /**
     * 检查更新的开关，同样是**设备级**的（不属于某个账号，清空数据也不该清掉）：
     * - [KEY_AUTO_UPDATE] 每次打开 App 时自动查一次（不再有 6 小时节流），缺键 = 开（默认开）。
     */
    private const val KEY_AUTO_UPDATE = "autoUpdate"
    /** 任务快结束前提醒（设备级）：开关 / 提前分钟数 / 当天已提醒过的键。 */
    private const val KEY_TASK_REMIND_ON = "taskRemindOn"
    private const val KEY_TASK_REMIND_MIN = "taskRemindMin"
    private const val KEY_TASK_REMIND_FIRED = "taskRemindFired"
    /**
     * 液态玻璃：同样是**设备级**的界面偏好（不进同步、不进账号数据、清空数据不清它）：
     * - [KEY_GLASS_ON] 开关（缺键 = 关）；
     * - [KEY_GLASS_STRENGTH] 表现强度 0..100（缺键 = 60）；
     * - [KEY_GLASS_BG] 背景预设 id（缺键 = "theme" 跟随主题色）；
     * - [KEY_GLASS_BG_CUSTOM] 自定义背景两色 "主色,辅色"。
     */
    private const val KEY_GLASS_ON = "glassOn"
    private const val KEY_GLASS_STRENGTH = "glassStrength"
    private const val KEY_GLASS_BG = "glassBg"
    private const val KEY_GLASS_BG_CUSTOM = "glassBgCustom"
    /** 界面状态：哪个 tab / 正在聊谁 / 草稿（见 [UiState]）。 */
    private const val KEY_UI_TAB = "uiTab"
    private const val KEY_UI_CHAT = "uiChat"
    private const val KEY_UI_DRAFT = "uiDraft"
    private const val KEY_UI_ACCOUNT = "uiAccount"

    /**
     * 某个账号那份数据的存储键（`acct_<id>`）。
     * 给「隔离副本按来源分开存」用：账号份坏掉时只清它自己的副本，别连坐镜像那份。
     */
    fun accountStorageKey(id: String): String = ACCT_PREFIX + id

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // ------------------------------------------------------------ 落盘单线程

    /** [save] 的执行线程：单线程 = FIFO，排队顺序就是调用顺序。daemon：进程退出不因它挂住。 */
    private val writeExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "well-store-writer").apply { isDaemon = true }
    }

    /**
     * 等 [save] 排进队列的活儿全部落盘（押一个空任务进队尾，等它跑完——FIFO 保证它前面的都干完了）。
     *
     * 账号级的同步写（[addAccount] / [switchAccount] / [removeAccount]…）和依赖「刚写过就读回来」的
     * 读（[load] / [loadAccount]）进门先调它：不排空的话，登录后 addAccount 刚写完新数据，
     * 队列里那条还睡着的旧 save 醒过来会把镜像盖回旧样子。这些函数本来就同步、本来就慢不了多少，
     * 等这一下换来的是写盘顺序和改造前完全一致。
     *
     * 最多等 10 秒：真卡成那样（盘出了问题）就放行，别让界面 ANR——落盘晚一点比打不开强。
     */
    private fun drainPendingSaves() {
        val done = CountDownLatch(1)
        writeExecutor.execute { done.countDown() }
        runCatching { done.await(10, TimeUnit.SECONDS) }
    }

    /**
     * 读全量数据。**区分「没存过」和「坏了」**：
     * - 没存过 → 调用方按首次启动处理，这是正常的；
     * - 坏了 → 调用方必须先备份原文并提示用户，绝不能直接按空数据处理再写回去，
     *   否则一次断电就把所有任务和打卡永久抹掉。
     */
    fun read(context: Context): LoadOutcome<AppData> {
        // 依赖「刚写过就读回来」的调用点不少（注册流程的 seed、坏数据隔离后的复查），
        // 先把排队的 save 落盘再读，读到的才不是旧镜像
        drainPendingSaves()
        return loadOutcome(prefs(context).getString(KEY_DATA, null)) { fromJson(it, legacyImageDayOf(context)) }
    }

    /** 只要数据本身：读不到（没存过或坏了）都给 null。老的调用点继续用它。 */
    fun load(context: Context): AppData? = (read(context) as? LoadOutcome.Ok)?.value

    /**
     * 把读不出来的原文另存一份（`<来源键>.corrupt-<时间>`），然后**不动原键**。
     * 返回存到哪儿了，给提示文案用；存不下就返回空串。
     *
     * [sourceKey] 是坏掉的那个键：镜像（`data`）和账号份（`acct_<id>`）**各存各的**。
     * 以前只有一个 `data.corrupt-*` 命名空间，结果是「账号 B 坏了」会把「镜像 A 的备份」删掉，
     * 移除任意一个账号又会把所有副本清空。
     *
     * 只留最新一份：每次损坏都新增一个键的话，这些副本里是整份个人数据的明文，
     * 会越攒越多，而且「注销账号」之后还留在设备上。
     *
     * 落盘放在 IO 线程：调用点在 ViewModel 的 `init` 里，主线程同步写整份原文
     * （可能几百 KB）会在「数据刚坏、用户最需要 App 能打开」的时候卡住甚至 ANR。
     */
    suspend fun quarantineBroken(context: Context, raw: String, sourceKey: String = KEY_DATA): String =
        withContext(Dispatchers.IO) {
            val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US)
                .format(java.util.Date())
            val key = "$sourceKey.corrupt-$stamp"
            runCatching {
                val ed = prefs(context).edit()
                corruptKeys(context, sourceKey).forEach { ed.remove(it) }
                ed.putString(key, raw)
                ed.commit()
                key
            }.getOrDefault("")
        }

    /** 某个来源隔离下来的坏数据副本的键名（正常情况最多一个）。 */
    fun corruptKeys(context: Context, sourceKey: String = KEY_DATA): List<String> {
        val prefix = "$sourceKey.corrupt-"
        return prefs(context).all.keys.filter { it.startsWith(prefix) }
    }

    /**
     * 删掉隔离副本。[sourceKey] 为 null 表示**所有来源**都清（清空数据 / 注销账号）。
     * 只移除一个账号时传它自己的键，别搞连坐。返回删了几个。
     */
    fun purgeCorrupt(context: Context, sourceKey: String? = null): Int {
        val keys = if (sourceKey == null) {
            prefs(context).all.keys.filter { it.contains(".corrupt-") }
        } else {
            corruptKeys(context, sourceKey)
        }
        if (keys.isEmpty()) return 0
        val ed = prefs(context).edit()
        keys.forEach { ed.remove(it) }
        ed.commit()
        return keys.size
    }

    /**
     * 有没有同意过隐私政策。**存在账号数据之外**：它是「这个人用过这台手机上的 Well」，
     * 不属于某个账号，清空数据、退出账号、移除账号都不该把它抹掉（否则每次都要重新勾）。
     */
    fun privacyAgreed(context: Context): Boolean = privacyVersion(context) >= PRIVACY_VERSION

    /**
     * 用户同意过第几版政策。
     * 早期版本只存了 true/false、没有版本号：那种情况按 1 算（当前版本也是第 1 版），
     * 不会被无谓地再问一遍。
     */
    fun privacyVersion(context: Context): Int {
        val p = prefs(context)
        if (p.contains(KEY_PRIVACY_VERSION)) return p.getInt(KEY_PRIVACY_VERSION, 0)
        return if (p.getBoolean(KEY_PRIVACY, false)) 1 else 0
    }

    fun setPrivacyAgreed(context: Context, version: Int = PRIVACY_VERSION) {
        prefs(context).edit()
            .putBoolean(KEY_PRIVACY, true)
            .putInt(KEY_PRIVACY_VERSION, version)
            .apply()
    }

    /**
     * 把「同意过哪一版」退回去，下次进来重新问一遍。
     *
     * **只在注销账号时用**：注销是「这个人从这台手机上消失」，下一个在这台手机上注册的
     * 可能是另一个人，不能继承上一个人的同意。
     * 退出登录 / 移除账号 / 清空数据都不该动它——那些是同一个人的操作，
     * 每次都问一遍只会让人烦到随手点「同意」。
     */
    fun resetPrivacyAgreed(context: Context) {
        prefs(context).edit()
            .remove(KEY_PRIVACY_VERSION)
            .remove(KEY_PRIVACY)
            .apply()
    }

    // ------------------------------------------------------------ 检查更新

    /**
     * 每次打开 App 时要不要自动查一次新版本。**缺键按「开」算**：这是功能默认值，
     * 只有用户自己去「我的」页关掉才变成 false（关掉之后写下的就是明确的 false）。
     * Well-1.0 起没有内置站点：没填更新站点地址时，开着也不会发任何请求。
     */
    fun autoUpdate(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_UPDATE, true)

    fun setAutoUpdate(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_UPDATE, on).apply()
    }

    // ------------------------------------------------------------ 任务快结束提醒（设备级，2026-12-22）

    /** 开关：缺键 = 关。 */
    fun taskRemindOn(context: Context): Boolean =
        prefs(context).getBoolean(KEY_TASK_REMIND_ON, false)

    fun setTaskRemindOn(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_TASK_REMIND_ON, on).apply()
    }

    /** 提前多少分钟（1..720），缺键 = 默认 15。 */
    fun taskRemindMinutes(context: Context): Int =
        prefs(context).getInt(KEY_TASK_REMIND_MIN, REMINDER_DEFAULT_MIN)
            .coerceIn(REMINDER_MIN_MINUTES, REMINDER_MAX_MINUTES)

    fun setTaskRemindMinutes(context: Context, minutes: Int) {
        prefs(context).edit()
            .putInt(KEY_TASK_REMIND_MIN, minutes.coerceIn(REMINDER_MIN_MINUTES, REMINDER_MAX_MINUTES))
            .apply()
    }

    /** 已经提醒过的「任务|日期」键（每条任务每天只提醒一次）。 */
    fun taskReminderFiredKeys(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_TASK_REMIND_FIRED, emptySet()).orEmpty().toSet()

    fun setTaskReminderFiredKeys(context: Context, keys: Set<String>) {
        prefs(context).edit().putStringSet(KEY_TASK_REMIND_FIRED, keys).apply()
    }

    // ------------------------------------------------------------ 液态玻璃（设备级界面偏好）

    /** 是否打开液态玻璃界面，默认关（关着就是原来的白卡灰底）。 */
    fun glassOn(context: Context): Boolean =
        prefs(context).getBoolean(KEY_GLASS_ON, false)

    fun setGlassOn(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_GLASS_ON, on).apply()
    }

    /** 表现强度 0..100，默认 60；越界夹住。 */
    fun glassStrength(context: Context): Int =
        prefs(context).getInt(KEY_GLASS_STRENGTH, GLASS_STRENGTH_DEFAULT)
            .coerceIn(GLASS_STRENGTH_MIN, GLASS_STRENGTH_MAX)

    fun setGlassStrength(context: Context, value: Int) {
        prefs(context).edit()
            .putInt(KEY_GLASS_STRENGTH, value.coerceIn(GLASS_STRENGTH_MIN, GLASS_STRENGTH_MAX))
            .apply()
    }

    /** 背景预设 id；不认识的 id 退回 "theme"。 */
    fun glassBg(context: Context): String =
        normalizeGlassBgId(prefs(context).getString(KEY_GLASS_BG, GLASS_BG_DEFAULT).orEmpty())

    fun setGlassBg(context: Context, id: String) {
        prefs(context).edit().putString(KEY_GLASS_BG, normalizeGlassBgId(id)).apply()
    }

    /** 自定义背景两色 "主色,辅色"；坏值退回默认两色。 */
    fun glassBgCustom(context: Context): String =
        normalizeGlassCustom(prefs(context).getString(KEY_GLASS_BG_CUSTOM, GLASS_BG_CUSTOM_DEFAULT).orEmpty())

    fun setGlassBgCustom(context: Context, colors: String) {
        prefs(context).edit().putString(KEY_GLASS_BG_CUSTOM, normalizeGlassCustom(colors)).apply()
    }

    /**
     * 写全量数据。用 apply()：内存立刻生效，磁盘异步落，打卡这种高频操作不卡 UI。
     *
     * 序列化本身也挪出调用线程：`toJson().toString()` 是全量拼 JSON，
     * 记录攒到几 MB 之后，打卡这种高频操作在主线程逐字拼会掉帧。所以 [save] 只把活儿
     * 排进 [writeExecutor]（单线程 FIFO，先后顺序和调用顺序一致）立刻返回。
     *
     * 除镜像 [KEY_DATA]，还要写这个账号自己那一份（`acct_<id>`），
     * 并把索引里的昵称/头像同步过去——否则换了头像，账号列表还是旧样子。
     * 两份一起写（同一个 editor），不会出现只写了一份、切回来数据变旧的情况。
     */
    fun save(context: Context, data: AppData) {
        val appCtx = context.applicationContext
        writeExecutor.execute { saveBlocking(appCtx, data) }
    }

    /**
     * [save] 的实际执行体，永远跑在 [writeExecutor] 这一条后台线程上。
     */
    private fun saveBlocking(context: Context, data: AppData) {
        val p = prefs(context)
        val json = toJson(data).toString()
        val ed = p.edit().putString(KEY_DATA, json)
        val id = data.profile?.id.orEmpty()
        if (id.isNotBlank()) {
            ed.putString(ACCT_PREFIX + id, json)
            val list = accounts(context)
            val idx = list.indexOfFirst { it.id == id }
            if (idx >= 0) {
                val old = list[idx]
                val name = data.profile?.nickname?.ifBlank { "我" } ?: "我"
                val color = data.profile?.avatarColor.orEmpty()
                val emoji = data.profile?.avatarEmoji.orEmpty()
                val photo = data.profile?.avatarImage.orEmpty()
                if (old.nickname != name || old.avatarColor != color || old.avatarEmoji != emoji || old.avatarImage != photo) {
                    val next = list.toMutableList()
                    next[idx] = old.copy(nickname = name, avatarColor = color, avatarEmoji = emoji, avatarImage = photo)
                    ed.putString(KEY_ACCOUNTS, accountsToJson(next))
                }
            }
        }
        ed.apply()
    }

    // ------------------------------------------------------------ 账号槽

    /** 本机用过的账号（不排序，排给界面自己按 lastUsedAt 排）。 */
    fun accounts(context: Context): List<AccountSlot> {
        val raw = prefs(context).getString(KEY_ACCOUNTS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = o.optString("id", "")
                if (id.isBlank()) return@mapNotNull null
                AccountSlot(
                    id = id,
                    code = o.optString("code", ""),
                    nickname = o.optString("nickname", "我").ifBlank { "我" },
                    avatarColor = o.optString("avatarColor", ""),
                    avatarEmoji = o.optString("avatarEmoji", ""),
                    avatarImage = o.optString("avatarImage", ""),
                    lastUsedAt = o.optLong("lastUsedAt", 0L),
                    needLogin = o.optBoolean("needLogin", false),
                )
            }
        }.getOrDefault(emptyList())
    }

    fun saveAccounts(context: Context, list: List<AccountSlot>) {
        drainPendingSaves()
        prefs(context).edit().putString(KEY_ACCOUNTS, accountsToJson(list)).apply()
    }

    /** 当前账号编号；空串表示在登录页。 */
    fun currentId(context: Context): String = prefs(context).getString(KEY_CURRENT, "") ?: ""

    /** 上次停在哪儿。读不到就给默认值（今日页、没在聊天、没草稿）。 */
    fun readUi(context: Context): UiState {
        val p = prefs(context)
        return UiState(
            tab = p.getInt(KEY_UI_TAB, 0),
            chat = p.getString(KEY_UI_CHAT, "") ?: "",
            draft = p.getString(KEY_UI_DRAFT, "") ?: "",
            account = p.getString(KEY_UI_ACCOUNT, "") ?: "",
        )
    }

    /** 写界面状态。退到后台时调一次就够，不用每敲一个字写一次盘。 */
    fun writeUi(context: Context, ui: UiState) {
        prefs(context).edit()
            .putInt(KEY_UI_TAB, ui.tab)
            .putString(KEY_UI_CHAT, ui.chat)
            .putString(KEY_UI_DRAFT, ui.draft)
            .putString(KEY_UI_ACCOUNT, ui.account)
            .apply()
    }

    /**
     * 启动时调一次：把老版本（只有一份 `data`、没有账号索引）迁成多账号结构。
     *
     * 老版本升级上来时 `current` 这个键根本不存在，所以用「键不存在」判断是不是第一次跑新版；
     * 迁完就写进去，第二次启动不会再走这里。
     */
    fun bootstrap(context: Context) {
        val p = prefs(context)
        if (p.contains(KEY_CURRENT)) return
        val existing = load(context)
        val id = existing?.profile?.id.orEmpty()
        val ed = p.edit()
        if (id.isNotBlank() && existing != null) {
            val json = toJson(existing).toString()
            ed.putString(ACCT_PREFIX + id, json)
            ed.putString(
                KEY_ACCOUNTS,
                accountsToJson(
                    listOf(
                        slotOf(
                            id = id,
                            code = existing.profile?.code.orEmpty(),
                            nickname = existing.profile?.nickname.orEmpty(),
                            avatarColor = existing.profile?.avatarColor.orEmpty(),
                            avatarEmoji = existing.profile?.avatarEmoji.orEmpty(),
                            lastUsedAt = System.currentTimeMillis(),
                            avatarImage = existing.profile?.avatarImage.orEmpty(),
                        ),
                    ),
                ),
            )
            ed.putString(KEY_CURRENT, id)
        } else {
            // 没身份的数据留在 data 里：下次注册时归新账号，登录页上也能提示「有 N 条没归属」
            ed.putString(KEY_CURRENT, "")
        }
        ed.apply()
    }

    /** 读某个账号存下来的那份；没有（或坏了）返回 null。老的调用点继续用它。 */
    fun loadAccount(context: Context, id: String): AppData? =
        (loadAccountOutcome(context, id) as? LoadOutcome.Ok)?.value

    /**
     * 读某个账号存下来的那份，分三态。
     *
     * 镜像 `KEY_DATA` 有 `read()` 的三态，账号自己那份 `acct_<id>` 以前还是
     * 「读不出来就当没有」，结果点账号什么都不发生。
     */
    fun loadAccountOutcome(context: Context, id: String): LoadOutcome<AppData> {
        if (id.isBlank()) return LoadOutcome.Empty
        drainPendingSaves()
        return loadOutcome(prefs(context).getString(ACCT_PREFIX + id, null)) {
            fromJson(it, legacyImageDayOf(context))
        }
    }

    /**
     * 老数据迁移：`Task.images`（任务级图片数组）→ `dayImages`（日期 → 编号列表）。
     * 每张图按**手机里这张 JPG 的保存日期**归到那天；文件不在 / 读不出日期就用迁移当天（今天）。
     * 只在读到老格式时调用；下一次写盘后存的就是 `dayImages`，不再走这里。
     */
    private fun legacyImageDayOf(context: Context): (String) -> String =
        { id -> ImageStore.savedDate(context, id) ?: todayStr() }

    /**
     * 新增（或覆盖）一个账号并把它设为当前。
     * 登录成功、注册成功都走这里——**不做任何合并**，这个账号的数据就是它自己的。
     */
    fun addAccount(context: Context, data: AppData) {
        drainPendingSaves()
        val id = data.profile?.id.orEmpty()
        if (id.isBlank()) return
        val now = System.currentTimeMillis()
        val slot = slotOf(
            id = id,
            code = data.profile?.code.orEmpty(),
            nickname = data.profile?.nickname.orEmpty(),
            avatarColor = data.profile?.avatarColor.orEmpty(),
            avatarEmoji = data.profile?.avatarEmoji.orEmpty(),
            lastUsedAt = now,
            avatarImage = data.profile?.avatarImage.orEmpty(),
        )
        val next = upsertAccount(accounts(context), slot)
        val json = toJson(data).toString()
        prefs(context).edit()
            .putString(KEY_ACCOUNTS, accountsToJson(next))
            .putString(ACCT_PREFIX + id, json)
            .putString(KEY_DATA, json)
            .putString(KEY_CURRENT, id)
            .apply()
    }

    /** 切到某个账号：把索引的使用时间刷新，返回它那份数据（本机没有就 null）。 */
    fun switchAccount(context: Context, id: String): AppData? {
        drainPendingSaves()
        val stored = loadAccount(context, id) ?: return null
        val now = System.currentTimeMillis()
        val next = accounts(context).map {
            if (it.id == id) it.copy(lastUsedAt = now) else it
        }
        prefs(context).edit()
            .putString(KEY_ACCOUNTS, accountsToJson(next))
            .putString(KEY_DATA, toJson(stored).toString())
            .putString(KEY_CURRENT, id)
            .apply()
        return stored
    }

    /**
     * 回到登录页：当前账号编号置空，数据都还在（只是不再「是」它）。
     * 镜像那份写成空白，但保留服务器地址——换个账号也不该把连服务器的方式弄丢。
     */
    fun clearCurrent(context: Context, serverUrl: String) {
        drainPendingSaves()
        val blank = AppData(
            profile = Profile("我", DEFAULT_SETTLE, false),
            pointsSince = "",
            serverUrl = customServer(serverUrl),
        )
        prefs(context).edit()
            .putString(KEY_CURRENT, "")
            .putString(KEY_DATA, toJson(blank).toString())
            .apply()
    }

    /**
     * 这个账号在别的手机上登录了，本机的通行证作废。
     *
     * 两件事：账号份里的 token 清空（不清的话下次换回来又撞一次）、
     * 索引里标 needLogin（登录页上显示「要重新登录」）。
     * 数据一个字节都不动——打卡、随手记都还在，重新登录后拿它们补齐服务器。
     *
     * **不动 current**：这时候界面上还盖着「已下线」的提示，等用户点掉再回登录页。
     */
    fun markNeedLogin(context: Context, id: String) {
        if (id.isBlank()) return
        drainPendingSaves()
        val p = prefs(context)
        val ed = p.edit()
        val stored = loadAccount(context, id)
        if (stored != null) {
            ed.putString(ACCT_PREFIX + id, toJson(stored.copy(token = "")).toString())
        }
        val list = accounts(context)
        val next = markNeedLoginIn(list, id)
        if (next !== list) ed.putString(KEY_ACCOUNTS, accountsToJson(next))
        ed.apply()
    }

    /**
     * 从这台手机上删掉一个账号（服务器上的不动）。
     *
     * [clearData] 表示「顺手把镜像也清成空白」。**只在自己主动移除账号时为 true**；
     * 建档失败时摘掉半成品账号必须传 false，否则会把登录页期间记下的数据一起抹掉。
     */
    fun removeAccount(context: Context, id: String, clearData: Boolean = true) {
        drainPendingSaves()
        // 这个账号名下的本机图片文件（头像 + 任务图 + 待传）：移除账号时一起删。
        // 先读出来再删存储键，否则删完就不知道它有哪些图片了。
        val ownedImages = loadAccount(context, id)?.let { ownedImageIds(it) }.orEmpty()
        val next = dropAccount(accounts(context), id)
        val isCurrent = currentId(context) == id
        val ed = prefs(context).edit()
            .putString(KEY_ACCOUNTS, accountsToJson(next))
            .remove(ACCT_PREFIX + id)
        if (clearData && isCurrent) {
            ed.putString(KEY_CURRENT, "")
            ed.putString(
                KEY_DATA,
                toJson(AppData(profile = Profile("我", DEFAULT_SETTLE, false))).toString(),
            )
        }
        ed.apply()
        // 主动移除 / 注销 = 这份人要从这台设备上消失，它自己的隔离副本（整份明文）也一并删掉。
        // 只删它自己的：以前这里是「清空所有来源」，移除一个账号会顺手把别人那份备份也删了
        // —— 那些副本本来是坏数据的最后一根救命稻草。
        if (clearData) {
            purgeCorrupt(context, ACCT_PREFIX + id)
            if (isCurrent) purgeCorrupt(context, KEY_DATA)
            ImageStore.deleteIds(context, ownedImages)
        }
    }

    /**
     * 摘掉一个「登记没成功」的半成品账号：删索引、删它那份数据，
     * 并把镜像写回 [mirror]（登记之前那份，可能带着登录页期间记的任务）。
     *
     * 和 [removeAccount] 的区别就在最后这步：那边写空白，这边写回原件。
     */
    fun dropHalfAccount(context: Context, id: String, mirror: AppData) {
        drainPendingSaves()
        val next = dropAccount(accounts(context), id)
        val ed = prefs(context).edit()
            .putString(KEY_ACCOUNTS, accountsToJson(next))
            .remove(ACCT_PREFIX + id)
        if (id.isNotBlank() && currentId(context) == id) {
            ed.putString(KEY_CURRENT, "")
            ed.putString(KEY_DATA, toJson(mirror).toString())
        }
        ed.apply()
    }

    // ---------------------------------------------------------------- 序列化

    fun toJson(data: AppData): JSONObject = JSONObject().apply {
        put("version", data.version)
        put(
            "profile",
            data.profile?.let { p ->
                JSONObject().apply {
                    put("nickname", p.nickname)
                    put("settleTime", p.settleTime)
                    put("useCustomSettle", p.useCustomSettle)
                    put("id", p.id)
                    // 身份码 / 手机号 / 密码散列是「凭据类」字段：加密后落盘。
                    // keystore 不可用时 [secured] 原样存明文，老数据读到时也自动升级。
                    put("code", secured(p.code))
                    put("phone", secured(p.phone))
                    put("password", secured(p.password))
                    put("avatarColor", p.avatarColor)
                    put("avatarEmoji", p.avatarEmoji)
                    put("avatarImage", p.avatarImage)
                    put("themeColor", p.themeColor)
                }
            } ?: JSONObject.NULL,
        )
        put("tasks", JSONArray().apply { data.tasks.forEach { put(taskToJson(it)) } })
        put("checkIns", JSONArray().apply { data.checkIns.forEach { put(checkInToJson(it)) } })
        put("misses", JSONArray().apply { data.misses.forEach { put(missToJson(it)) } })
        put(
            "group",
            JSONObject().apply {
                put("name", data.group.name)
                put("settleTime", data.group.settleTime)
            },
        )
        put("pointsSince", data.pointsSince)
        put("token", secured(data.token))
        put("serverSince", data.serverSince)
        // poll 专用游标：和 serverSince 分开存，两条通道互不推对方的基线。
        // 账号槽走的是同一个 toJson，所以这里加了就等于所有落盘点都覆盖到了。
        put("pollSince", data.pollSince)
        put("sentPhone", secured(data.sentPhone))
        put("sentPw", secured(data.sentPw))
        put("sentCode", secured(data.sentCode))
        put("serverApiVer", data.serverApiVersion)
        put("quotaPaused", data.quotaPaused)
        // 服务器那份的份量：null 存成 JSON null；老版本读到会忽略这个键
        put(
            "serverCopy",
            data.serverCopy?.let { c ->
                JSONObject().apply {
                    put("tasks", c.tasks)
                    put("checkIns", c.checkIns)
                    put("pointsToday", c.pointsToday)
                    put("pointsTotal", c.pointsTotal)
                    put("partners", c.partners)
                    put("at", c.at)
                }
            } ?: JSONObject.NULL,
        )
        // 只存用户真填过的地址：空串 = 没配过（没配过就不该在盘上留一串默认地址，
        // 否则下次打开面板又成了「预填」，
        put("serverUrl", customServer(data.serverUrl))
        // 更新与反馈站点（Well-1.0）：空串 = 未配置，不存在任何内置默认值
        // （和 serverUrl 同一个道理：没配过就该是空的，面板上才不会预填）
        put("updateBase", data.updateBase)
        // 反馈页地址（Well-1.0，选填）：空串 = 不显示问题反馈入口
        put("feedbackPage", data.feedbackPage)
        put("partners", JSONArray().apply { data.partners.forEach { put(partnerToJson(it)) } })
        put("messages", JSONArray().apply { data.messages.forEach { put(messageToJson(it)) } })
        put("chats", JSONArray().apply { data.chats.forEach { put(chatToJson(it)) } })
        put("requests", JSONArray().apply { data.requests.forEach { put(requestToJson(it)) } })
        put("outgoing", JSONArray().apply { data.outgoing.forEach { put(outgoingToJson(it)) } })
        put("notes", JSONArray().apply { data.notes.forEach { put(noteToJson(it)) } })
        put("ackedTasks", data.ackedTasks)
        put("ackedCheckIns", data.ackedCheckIns)
        put("ackedPoints", data.ackedPoints)
        put(
            "share",
            JSONObject().apply {
                put("global", data.share.global)
                put("points", data.share.points)
                put(
                    "partners",
                    JSONObject().apply { data.share.partners.forEach { (k, v) -> put(k, v) } },
                )
            },
        )
        // 积分配置：全部默认关 / 按老规则，缺键也能正常读
        put("pointsEnabled", data.pointsEnabled)
        put("makeupScore", data.makeupScore)
        put("deductScore", data.deductScore)
        put("deductSince", data.deductSince)
        put("rankShow", data.rankShow)
        // 图片待传 / 待删队列：只存本机，不上行
        put("pendingImages", JSONArray().apply { data.pendingImages.forEach { put(it) } })
        put("pendingImageDeletes", JSONArray().apply { data.pendingImageDeletes.forEach { put(it) } })
        // 已删除打卡记录的墓碑：只存编号数组，缺键读成空列表
        put("deletedCheckIns", JSONArray().apply { data.deletedCheckIns.forEach { put(it) } })
        // 自定义打卡周期：当前设置 + 历史设置（按生效日）
        put("cycle", cycleToJson(data.cycle))
        put("cycleHistory", JSONArray().apply { data.cycleHistory.forEach { put(cycleToJson(it)) } })
    }

    /** 周期设置 → JSON。未配置时 days = 0。 */
    internal fun cycleToJson(c: CycleConfig): JSONObject = JSONObject().apply {
        put("modeId", c.modeId)
        put("from", c.from)
        put("days", c.days)
        put("anchor", c.anchor)
        put(
            "slots",
            JSONArray().apply {
                c.slots.forEach { s ->
                    put(
                        JSONObject().apply {
                            put("day", s.day)
                            put("taskId", s.taskId)
                            put("time", s.time)
                            put("enabled", s.enabled)
                        },
                    )
                }
            },
        )
    }

    /** 读周期设置；坏数据 / 缺字段按未配置处理，不炸。 */
    internal fun cycleFromJson(o: JSONObject?): CycleConfig {
        if (o == null) return CycleConfig()
        val slots = o.optJSONArray("slots").let { arr ->
            if (arr == null) emptyList() else (0 until arr.length()).mapNotNull { i ->
                val s = arr.optJSONObject(i) ?: return@mapNotNull null
                val day = s.optInt("day", 0)
                val taskId = s.optString("taskId", "")
                val time = s.optString("time", "")
                if (day <= 0 || taskId.isBlank() || time.isBlank()) return@mapNotNull null
                CycleSlot(day = day, taskId = taskId, time = time, enabled = s.optBoolean("enabled", true))
            }
        }
        return CycleConfig(
            from = o.optString("from", ""),
            days = o.optInt("days", 0),
            anchor = o.optInt("anchor", 1),
            slots = slots,
            modeId = o.optString("modeId", "").take(64),
        )
    }

    fun fromJson(raw: String, legacyDayOf: ((String) -> String)? = null): AppData {
        val o = JSONObject(raw)
        val profile = if (o.isNull("profile")) {
            null
        } else {
            o.optJSONObject("profile")?.let { p ->
                Profile(
                    nickname = p.optString("nickname", "我").ifBlank { "我" },
                    settleTime = p.optString("settleTime", DEFAULT_SETTLE).ifBlank { DEFAULT_SETTLE },
                    useCustomSettle = p.optBoolean("useCustomSettle", false),
                    id = p.optString("id", ""),
                    code = revealed(p.optString("code", "")),
                    phone = revealed(p.optString("phone", "")),
                    password = revealed(p.optString("password", "")),
                    avatarColor = p.optString("avatarColor", ""),
                    avatarEmoji = p.optString("avatarEmoji", ""),
                    avatarImage = p.optString("avatarImage", ""),
                    themeColor = p.optString("themeColor", ""),
                )
            }
        }
        val groupObj = o.optJSONObject("group")
        val group = Group(
            name = groupObj?.optString("name", "")?.ifBlank { "我的小组" } ?: "我的小组",
            settleTime = groupObj?.optString("settleTime", "")?.ifBlank { DEFAULT_SETTLE }
                ?: DEFAULT_SETTLE,
        )
        return AppData(
            version = o.optInt("version", 1),
            profile = profile,
            tasks = o.optJSONArray("tasks").mapObjects { taskFromJson(it, legacyDayOf) },
            checkIns = o.optJSONArray("checkIns").mapObjects { checkInFromJson(it) },
            misses = o.optJSONArray("misses").mapObjects { missFromJson(it) },
            group = group,
            pointsSince = o.optString("pointsSince", ""),
            token = revealed(o.optString("token", "")),
            serverSince = o.optString("serverSince", ""),
            // 老版本没有这个键：读成空串 = 第一轮 poll 从头带（无害，只多几条聊天）。
            // 老存量数据走到这里也不会崩。
            pollSince = o.optString("pollSince", ""),
            // 存量那份里的默认地址是兜底写进去的，不是用户填的：读成空串
            serverUrl = customServer(o.optString("serverUrl", "")),
            // 老版本没有这个键 / 没填过：读成空串 = 未配置（Well-1.0 起没有内置站点）
            updateBase = o.optString("updateBase", ""),
            // 老版本没有这个键：读成空串 = 不显示问题反馈入口
            feedbackPage = o.optString("feedbackPage", ""),
            partners = o.optJSONArray("partners").mapObjects { partnerFromJson(it) },
            messages = o.optJSONArray("messages").mapObjects { messageFromJson(it) },
            chats = o.optJSONArray("chats").mapObjects { chatFromJson(it) },
            requests = o.optJSONArray("requests").mapObjects { requestFromJson(it) },
            outgoing = o.optJSONArray("outgoing").mapObjects { outgoingFromJson(it) },
            notes = o.optJSONArray("notes").mapObjects { noteFromJson(it) },
            ackedTasks = o.optString("ackedTasks", ""),
            ackedCheckIns = o.optString("ackedCheckIns", ""),
            ackedPoints = o.optString("ackedPoints", ""),
            sentPhone = revealed(o.optString("sentPhone", "")),
            sentPw = revealed(o.optString("sentPw", "")),
            // 老版本没有这个键：读成空串 = 下一轮同步会把身份码带一次（服务器照收，无害）
            sentCode = revealed(o.optString("sentCode", "")),
            // 读不到就是 0 = 不知道对面是谁 → 老老实实每轮都带身份码
            serverApiVersion = o.optInt("serverApiVer", 0),
            // 老版本那三个单值字段（quotaField / quotaCurrent / quotaLimit）不再读：
            // 它们表达不了「两类同时超限」，现在统一用 quotaPaused 这一串
            quotaPaused = o.optString("quotaPaused", ""),
            // 老版本没有这个键 → optJSONObject 返回 null（= 还没同步过 / 老服务器）
            serverCopy = o.optJSONObject("serverCopy")?.let { c ->
                ServerCopy(
                    tasks = c.optInt("tasks", 0),
                    checkIns = c.optInt("checkIns", 0),
                    pointsToday = c.optDouble("pointsToday", 0.0),
                    pointsTotal = c.optDouble("pointsTotal", 0.0),
                    partners = c.optInt("partners", 0),
                    at = c.optString("at", ""),
                )
            },
            share = o.optJSONObject("share")?.let { s ->
                PartnerShare(
                    global = s.optBoolean("global", false),
                    partners = s.optJSONObject("partners").let { m ->
                        if (m == null) emptyMap() else m.keys().asSequence()
                            .associateWith { m.optBoolean(it, false) }
                    },
                    // 老版本没有这一项：读成 true（那时积分和任务是同一个开关）
                    points = s.optBoolean("points", true),
                )
            } ?: PartnerShare(),
            // 老版本的用户没有这个键：积分一律从「关」开始
            pointsEnabled = o.optBoolean("pointsEnabled", false),
            makeupScore = o.optBoolean("makeupScore", true),
            deductScore = o.optBoolean("deductScore", true),
            deductSince = o.optString("deductSince", ""),
            rankShow = o.optInt("rankShow", -1),
            pendingImages = o.optJSONArray("pendingImages").let { arr ->
                if (arr == null) emptyList() else (0 until arr.length()).mapNotNull { arr.optString(it, "").takeIf(String::isNotBlank) }
            },
            pendingImageDeletes = o.optJSONArray("pendingImageDeletes").let { arr ->
                if (arr == null) emptyList() else (0 until arr.length()).mapNotNull { arr.optString(it, "").takeIf(String::isNotBlank) }
            },
            // 删除打卡记录的墓碑：老数据没有这个键 → 空列表
            deletedCheckIns = o.optJSONArray("deletedCheckIns").let { arr ->
                if (arr == null) emptyList() else (0 until arr.length()).mapNotNull { arr.optString(it, "").takeIf(String::isNotBlank) }
            },
            // 自定义打卡周期：老数据没有这个键 → 未配置
            cycle = cycleFromJson(o.optJSONObject("cycle")),
            cycleHistory = o.optJSONArray("cycleHistory").mapObjects { cycleFromJson(it) },
        )
    }

    private fun taskToJson(t: Task): JSONObject = JSONObject().apply {
        put("id", t.id)
        put("title", t.title)
        put("kind", t.kind.name)
        put("color", t.color)
        put("weekdays", JSONArray().apply { t.weekdays.forEach { put(it) } })
        put("deadline", t.deadline ?: JSONObject.NULL)
        put("dueDate", t.dueDate ?: JSONObject.NULL)
        put("archived", t.archived)
        // 结束时间：删除 / 改名后旧任务转为已结束，打卡、积分、图片历史都留着
        put("endedAt", t.endedAt ?: JSONObject.NULL)
        put("createdAt", t.createdAt)
        // 按天挂的图片：日期 → 编号数组；老版本那会儿是平的 images 数组，已迁移
        put(
            "dayImages",
            JSONObject().apply {
                t.dayImages.toSortedMap().forEach { (day, ids) ->
                    put(day, JSONArray().apply { ids.forEach { put(it) } })
                }
            },
        )
    }

    /**
     * 读一条任务。优先读 `dayImages`；没有这个键就读老的 `images` 数组并迁移：
     * 每张图用 [legacyDayOf] 给出归属日（手机里文件的保存日期），没给或返回空就用今天。
     */
    internal fun taskFromJson(o: JSONObject, legacyDayOf: ((String) -> String)? = null): Task = Task(
        id = o.optString("id", ""),
        title = o.optString("title", ""),
        kind = o.optString("kind", TaskKind.DAILY.name)
            .let { name -> TaskKind.entries.firstOrNull { it.name == name } ?: TaskKind.DAILY },
        color = o.optString("color", TASK_COLORS.first()),
        weekdays = o.optJSONArray("weekdays").let { arr ->
            if (arr == null) emptyList() else (0 until arr.length()).map { arr.optInt(it) }
        },
        deadline = o.optNullableString("deadline"),
        dueDate = o.optNullableString("dueDate"),
        archived = o.optBoolean("archived", false),
        endedAt = o.optNullableString("endedAt"),
        createdAt = o.optString("createdAt", ""),
        dayImages = taskDayImagesFromJson(o, legacyDayOf),
    )

    private fun taskDayImagesFromJson(o: JSONObject, legacyDayOf: ((String) -> String)?): Map<String, List<String>> {
        val obj = o.optJSONObject("dayImages")
        if (obj != null) {
            val raw = HashMap<String, List<String>>()
            for (key in obj.keys()) {
                val arr = obj.optJSONArray(key) ?: continue
                raw[key] = (0 until arr.length()).map { arr.optString(it, "") }
            }
            return sanitizeDayImages(raw)
        }
        val arr = o.optJSONArray("images") ?: return emptyMap()
        val ids = (0 until arr.length()).map { arr.optString(it, "") }
        return legacyImagesToDayImages(ids, todayStr()) { id -> legacyDayOf?.invoke(id) }
    }

    private fun checkInToJson(c: CheckIn): JSONObject = JSONObject().apply {
        put("id", c.id)
        put("taskId", c.taskId)
        put("date", c.date)
        put("at", c.at)
        put("makeup", c.makeup)
        put("points", c.points ?: JSONObject.NULL)
        // 迟到标签快照：null = 老记录没有快照
        put("late", c.late?.let { it } ?: JSONObject.NULL)
    }

    internal fun checkInFromJson(o: JSONObject): CheckIn = CheckIn(
        id = o.optString("id", ""),
        taskId = o.optString("taskId", ""),
        date = o.optString("date", ""),
        at = o.optString("at", ""),
        makeup = o.optBoolean("makeup", false),
        points = o.optNullableDouble("points"),
        late = if (o.has("late") && !o.isNull("late")) o.optBoolean("late", false) else null,
    )

    private fun missToJson(m: PointMiss): JSONObject = JSONObject().apply {
        put("id", m.id)
        put("taskId", m.taskId)
        put("date", m.date)
        put("points", m.points)
        put("at", m.at)
    }

    internal fun missFromJson(o: JSONObject): PointMiss = PointMiss(
        id = o.optString("id", ""),
        taskId = o.optString("taskId", ""),
        date = o.optString("date", ""),
        points = o.optDouble("points", DEFAULT_POINTS),
        at = o.optString("at", ""),
    )

    // ------------------------------------------------------------ 伙伴那一套

    internal fun partnerToJson(p: Partner): JSONObject = JSONObject().apply {
        put("id", p.id)
        put("nickname", p.nickname)
        put("avatarColor", p.avatarColor)
        put("avatarEmoji", p.avatarEmoji)
        put("avatarImage", p.avatarImage)
        put("code", p.code)
        put("streak", p.streak)
        put("points", p.points ?: JSONObject.NULL)
        put("lastActive", p.lastActive)
        put("tasksHidden", p.tasksHidden)
        put("pointsHidden", p.pointsHidden)
        put("tasks", JSONArray().apply { p.tasks.forEach { put(partnerTaskToJson(it)) } })
    }

    internal fun partnerFromJson(o: JSONObject): Partner = Partner(
        id = o.optString("id", ""),
        nickname = o.optString("nickname", "伙伴"),
        avatarColor = o.optString("avatarColor", ""),
        avatarEmoji = o.optString("avatarEmoji", ""),
        avatarImage = o.optString("avatarImage", ""),
        code = o.optString("code", ""),
        streak = o.optInt("streak", 0),
        points = o.optNullableDouble("points"),
        tasks = o.optJSONArray("tasks").mapObjects { partnerTaskFromJson(it) },
        lastActive = o.optString("lastActive", ""),
        tasksHidden = o.optBoolean("tasksHidden", false),
        pointsHidden = o.optBoolean("pointsHidden", false),
    )

    private fun partnerTaskToJson(t: PartnerTask): JSONObject = JSONObject().apply {
        put("title", t.title)
        put("color", t.color)
        put("done", t.done)
        put("late", t.late)
        put("deadline", t.deadline)
        put("doneAt", t.doneAt)
        put("images", JSONArray().apply { t.images.forEach { put(it) } })
    }

    private fun partnerTaskFromJson(o: JSONObject): PartnerTask = PartnerTask(
        title = o.optString("title", ""),
        color = o.optString("color", TASK_COLORS.first()),
        done = o.optBoolean("done", false),
        late = o.optBoolean("late", false),
        deadline = o.optString("deadline", ""),
        doneAt = o.optString("doneAt", ""),
        images = o.optJSONArray("images").let { arr ->
            if (arr == null) emptyList() else sanitizeImageIds((0 until arr.length()).map { arr.optString(it, "") })
        },
    )

    internal fun messageToJson(m: AppMessage): JSONObject = JSONObject().apply {
        put("id", m.id)
        put("kind", m.kind)
        put("fromId", m.fromId)
        put("fromName", m.fromName)
        put("text", m.text)
        put("at", m.at)
        put("read", m.read)
        put("outgoing", m.outgoing)
    }

    internal fun messageFromJson(o: JSONObject): AppMessage = AppMessage(
        id = o.optString("id", ""),
        kind = o.optString("kind", "urge"),
        fromId = o.optString("fromId", ""),
        fromName = o.optString("fromName", ""),
        text = o.optString("text", ""),
        at = o.optString("at", ""),
        read = o.optBoolean("read", false),
        outgoing = o.optBoolean("outgoing", false),
    )

    internal fun chatToJson(c: ChatMessage): JSONObject = JSONObject().apply {
        put("id", c.id)
        put("partnerId", c.partnerId)
        put("mine", c.mine)
        put("text", c.text)
        put("at", c.at)
        put("read", c.read)
    }

    internal fun chatFromJson(o: JSONObject): ChatMessage = ChatMessage(
        id = o.optString("id", ""),
        partnerId = o.optString("partnerId", ""),
        mine = o.optBoolean("mine", false),
        text = o.optString("text", ""),
        at = o.optString("at", ""),
        read = o.optBoolean("read", false),
    )

    internal fun requestToJson(r: PartnerRequest): JSONObject = JSONObject().apply {
        put("id", r.id)
        put("fromId", r.fromId)
        put("fromName", r.fromName)
        put("avatarColor", r.avatarColor)
        put("at", r.at)
        put("avatarImage", r.avatarImage)
    }

    internal fun requestFromJson(o: JSONObject): PartnerRequest = PartnerRequest(
        id = o.optString("id", ""),
        fromId = o.optString("fromId", ""),
        fromName = o.optString("fromName", ""),
        avatarColor = o.optString("avatarColor", ""),
        at = o.optString("at", ""),
        avatarImage = o.optString("avatarImage", ""),
    )

    internal fun outgoingToJson(r: OutgoingRequest): JSONObject = JSONObject().apply {
        put("id", r.id)
        put("toId", r.toId)
        put("nickname", r.nickname)
        put("at", r.at)
    }

    internal fun outgoingFromJson(o: JSONObject): OutgoingRequest = OutgoingRequest(
        id = o.optString("id", ""),
        toId = o.optString("toId", ""),
        // 先判 isNull：AOSP 的 org.json 遇到「键存在、值是 null」时，optString 会返回字符串
        // "null" 而不是走默认值，`ifBlank` 兜不住，界面就会把 null 当名字显示。
        // 判断本身抽成 [outgoingNickname]（纯函数），JVM 单测里 org.json 是桩，只有它能测。
        nickname = outgoingNickname(if (o.isNull("nickname")) null else o.optString("nickname", "")),
        at = o.optString("at", ""),
    )

    // ------------------------------------------------------------ 随手记

    internal fun noteToJson(n: Note): JSONObject = JSONObject().apply {
        put("id", n.id)
        put("text", n.text)
        put("at", n.at)
    }

    internal fun noteFromJson(o: JSONObject): Note = Note(
        id = o.optString("id", ""),
        text = o.optString("text", ""),
        at = o.optString("at", ""),
    )

    // ------------------------------------------------------------ 番茄钟
    //
    // 单独一个 SharedPreferences 文件：前台服务每秒读一次，混进 data 那份大 JSON 里
    // 会每秒连带任务、打卡、聊天一起重写。

    private const val POMO_PREFS = "well_pomo"
    private const val KEY_POMO = "pomo"

    private fun pomoPrefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(POMO_PREFS, Context.MODE_PRIVATE)

    fun loadPomo(context: Context): Pomo {
        val raw = pomoPrefs(context).getString(KEY_POMO, null) ?: return Pomo()
        return runCatching {
            val o = JSONObject(raw)
            Pomo(
                mode = o.optString("mode", "focus").let { if (it == "break") "break" else "focus" },
                focusMin = o.optInt("focusMin", 25).coerceIn(1, 180),
                breakMin = o.optInt("breakMin", 5).coerceIn(1, 180),
                started = o.optBoolean("started", false),
                running = o.optBoolean("running", false),
                endsAt = o.optLong("endsAt", 0L),
                remainMs = o.optLong("remainMs", 0L),
                doneDate = o.optString("doneDate", ""),
                doneCount = o.optInt("doneCount", 0),
            )
        }.getOrDefault(Pomo())
    }

    fun savePomo(context: Context, p: Pomo) {
        val o = JSONObject().apply {
            put("mode", p.mode)
            put("focusMin", p.focusMin)
            put("breakMin", p.breakMin)
            put("started", p.started)
            put("running", p.running)
            put("endsAt", p.endsAt)
            put("remainMs", p.remainMs)
            put("doneDate", p.doneDate)
            put("doneCount", p.doneCount)
        }
        pomoPrefs(context).edit().putString(KEY_POMO, o.toString()).apply()
    }

    fun clearPomo(context: Context) {
        pomoPrefs(context).edit().remove(KEY_POMO).apply()
    }
}

// ------------------------------------------------------------ JSON 小工具

/**
 * 凭据类字段的落盘加密：[AppCipher.encrypt] 拿不到密钥时原样存明文
 * （个别设备 keystore 不可用，宁可明文也不能丢数据）。
 */
internal fun secured(value: String): String = AppCipher.encrypt(value) ?: value

/**
 * [secured] 的逆操作：老版本存下的明文（没有 `enc.v1.` 前缀）原样返回；
 * 认得前缀但解不开（密钥损毁）返回空串——该字段按「没有」处理
 * （token 没了 = 重新登录；密码散列没了 = 重输密码），任务打卡不受影响。
 */
internal fun revealed(raw: String): String = AppCipher.decrypt(raw) ?: ""

/**
 * 「等对方同意」那一行该显示什么名字。
 *
 * 服务端**不再下发昵称**（加伙伴在被同意之前，任何接口都不给真名），
 * 所以三种坏输入都要落到 [UNKNOWN_PARTNER_NAME]：缺键、显式 null、空串。
 * 另外那个字面量 `"null"` 也要挡：老版本用 `optString` 读过 JSON null 之后会把字符串
 * `"null"` 写进本机那份 JSON，这种脏记录已经存在用户手机上了，读回来就是四个字母。
 *
 * 抽成纯函数是为了能测：JVM 单测里 `org.json` 是「not mocked」的桩，
 * `JSONObject.optString` 那种行为根本跑不起来（见 `StoreLoadTest`）。
 */
internal fun outgoingNickname(raw: String?): String =
    if (raw.isNullOrBlank() || raw == "null") UNKNOWN_PARTNER_NAME else raw

/** JSON 里用 JSONObject.NULL 表示可空字段，读的时候要区分「没这个 key / null」和 true。 */
private fun JSONObject.optNullableString(key: String): String? {
    if (!has(key) || isNull(key)) return null
    val v = optString(key, "")
    return v.ifBlank { null }
}

private fun JSONObject.optNullableDouble(key: String): Double? {
    if (!has(key) || isNull(key)) return null
    val v = optDouble(key, Double.NaN)
    return if (v.isNaN()) null else v
}

internal inline fun <T> JSONArray?.mapObjects(read: (JSONObject) -> T): List<T> {
    if (this == null) return emptyList()
    val out = ArrayList<T>(length())
    for (i in 0 until length()) {
        val item = optJSONObject(i) ?: continue
        out += read(item)
    }
    return out
}
