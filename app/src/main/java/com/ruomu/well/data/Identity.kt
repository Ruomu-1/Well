package com.ruomu.well.data

import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.random.Random
import kotlin.random.asKotlinRandom

/**
 * 身份码与密码散列。**全是纯函数，可以在 JVM 单测里直接跑**（不碰 Android 类）。
 *
 * 密码散列格式与服务器、网页版完全一致：`v2.<迭代次数>.<盐>.<散列>`，
 * 用的是 PBKDF2-HMAC-SHA256、32 字节输出、base64url 不带填充。
 * 服务器拿这个串自己算一遍来核对，所以两边的实现必须逐字节一致。
 *
 * 为什么自己写 PBKDF2 而不用 `SecretKeyFactory("PBKDF2WithHmacSHA256")`：
 * 那个算法在 Android 上要 API 26 才有，本工程 minSdk 24；自己用 Mac("HmacSHA256") 拼，
 * 24 上也能跑，而且能在电脑上跑单测对答案。
 */
object Identity {

    /** 去掉了 I、O、0、1：手抄身份码时这几个最容易认错。 */
    const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    const val CODE_LEN = 8
    const val DEFAULT_ITERATIONS = 100_000

    /**
     * 本机核对散列串时允许的最大迭代次数（**服务端那个 `MAX_ITERATIONS` 是另一个数，也是另一个判据**）。
     *
     * 客户端的判据是「自保」：散列串里写着迭代次数，本机那份数据被改成 `v2.999999999.…` 时
     * 不能照着跑——那会是几十亿轮 HMAC，界面直接卡死。超过上限一律当「格式不认识」处理。
     * 这里读的是**自己手机上存下来的**串，数据本来就在用户手里，所以闸门可以很松（200 万，
     * 是默认 10 万的 20 倍，够容纳以后加强而不必再改这一版）。
     *
     * 服务端的判据是「别人不能占我的 CPU」：它读的是**任何自称客户端的人送上来的**串，
     * 按 200 万算一轮要 248 毫秒（实测；10 万轮只要 25 毫秒），一个请求就能把事件循环占住
     * 四分之一秒，几十个请求就把所有人的同步堵死。所以服务端收到 200 万，留 2 倍余量就够。
     *
     * **两个数有意不同，不要为了「看起来一致」把它们改成同一个**：
     * 一个防的是本机脏数据，一个防的是远端算力放大。
     */
    const val MAX_ITERATIONS = 2_000_000

    private val phoneRule = Regex("^1\\d{10}$")

    /** 身份码当成凭据的一半用，随机源必须和盐一样是密码学随机的（不再是 kotlin.random 的默认源）。 */
    private val secureRandom = SecureRandom()

    /** 8 位，且每个字符都在字母表里。字母表本身就排除了 I、O、0、1，和网页版一致。 */
    fun isValidCode(raw: String): Boolean = raw.length == CODE_LEN && raw.all { it in ALPHABET }

    fun isValidPhone(raw: String): Boolean = phoneRule.matches(raw)

    /**
     * 把用户手打的字符整理成身份码：转大写、丢掉字母表以外的字符、最多 8 位。
     * 这样粘贴进来的空格、小写、连字符都不会导致「看起来一样却登不进去」。
     */
    fun normalizeCode(raw: String): String =
        raw.uppercase().filter { it in ALPHABET }.take(CODE_LEN)

    /** 随机生成 8 位身份码。传 [rand] 可以在单测里固定序列。 */
    fun generateCode(rand: Random = secureRandom.asKotlinRandom()): String =
        buildString(CODE_LEN) { repeat(CODE_LEN) { append(ALPHABET[rand.nextInt(ALPHABET.length)]) } }

    /** 生成散列串。盐默认 16 字节随机；单测里传固定盐才对得上答案。 */
    fun hashPassword(
        password: String,
        salt: ByteArray = randomSalt(),
        iterations: Int = DEFAULT_ITERATIONS,
    ): String {
        require(password.isNotEmpty()) { "密码不能为空" }
        require(iterations > 0) { "迭代次数必须大于 0" }
        val dk = pbkdf2(password.toByteArray(Charsets.UTF_8), salt, iterations, 32)
        return "v2.$iterations.${Base64Url.encode(salt)}.${Base64Url.encode(dk)}"
    }

    /**
     * 核对密码。格式不对、字段缺失、算出来不一致都返回 false，不抛异常——
     * 登录路径上任何一处异常都会变成「点了没反应」，这里必须给确定答案。
     *
     * **v1（`v1.<djb2>.<长度>`）一律不认**：那是网页版早期留下的无盐弱散列，
     * 离线几秒就能破，本机核对里留这条「能认就认」的兼容路等于留后门。存量 v1 散列落到这里
     * 就是 false，调用方按「密码对不上」走重新登录——服务端仍保留 v1 核对、且登录成功时自动
     * 把它升级成 v2（见服务端 `reportWeakHashes` / `strongEnoughHash`），所以老账号不会被锁死。
     */
    fun verifyPassword(stored: String, password: String): Boolean {
        if (stored.isBlank() || password.isEmpty()) return false
        val parts = stored.split('.')
        if (parts.size != 4 || parts[0] != "v2") return false
        val iterations = parts[1].toIntOrNull() ?: return false
        if (iterations <= 0 || iterations > MAX_ITERATIONS) return false
        val salt = Base64Url.decode(parts[2]) ?: return false
        val expect = Base64Url.decode(parts[3]) ?: return false
        if (expect.isEmpty()) return false
        val calc = pbkdf2(password.toByteArray(Charsets.UTF_8), salt, iterations, expect.size)
        return constantTimeEquals(calc, expect)
    }

    // ------------------------------------------------------------ 底层

    /**
     * 盐 16 字节随机。随机源复用上面的类级 [secureRandom]：
     * `SecureRandom()` 每次都取一遍系统熵源、建一个新实例，注册 / 改密码这种
     * 瞬时多次调用的场景白付一次开销；类级实例线程安全，一个就够。
     */
    private fun randomSalt(): ByteArray = ByteArray(16).also { secureRandom.nextBytes(it) }

    /**
     * PBKDF2：DK = T1 || T2 || ...，Ti = F(P, S, c, i)，F = U1 xor U2 xor ... xor Uc。
     * 按 RFC 8018 写的，和 Node 的 crypto.pbkdf2Sync、Java 的 SecretKeyFactory 结果一致。
     *
     * **Mac 实例在整轮循环里复用**：HMAC 的密钥是固定的（就是密码），
     * 每轮都 `Mac.getInstance` + `init` 的话，这两步要占总耗时的八成以上，
     * 10 万轮在手机上就是好几秒。`doFinal` 之后 Mac 会自动回到 init 后的状态，直接接着用。
     */
    fun pbkdf2(password: ByteArray, salt: ByteArray, iterations: Int, dkLen: Int): ByteArray {
        require(iterations > 0) { "迭代次数必须大于 0" }
        require(dkLen > 0) { "输出长度必须大于 0" }
        val out = ByteArray(dkLen)
        // 空密码会让 SecretKeySpec 抛「Empty key」，PBKDF2 本身也没定义空密码，这里补一个 0 字节
        val key = if (password.isEmpty()) byteArrayOf(0) else password
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        fun hmac(data: ByteArray): ByteArray {
            mac.reset()
            return mac.doFinal(data)
        }
        var block = 1
        var offset = 0
        while (offset < dkLen) {
            val blockIndex = byteArrayOf(
                (block ushr 24).toByte(),
                (block ushr 16).toByte(),
                (block ushr 8).toByte(),
                block.toByte(),
            )
            var u = hmac(salt + blockIndex)
            val t = u.copyOf()
            for (i in 1 until iterations) {
                u = hmac(u)
                for (j in t.indices) t[j] = (t[j].toInt() xor u[j].toInt()).toByte()
            }
            val n = minOf(t.size, dkLen - offset)
            System.arraycopy(t, 0, out, offset, n)
            offset += n
            block++
        }
        return out
    }

    /** 逐字节都比较完再返回，不让人从「快慢」里猜密码。 */
    private fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean {
        if (a.size != b.size) return false
        var diff = 0
        for (i in a.indices) diff = diff or (a[i].toInt() xor b[i].toInt())
        return diff == 0
    }
}

/**
 * URL 安全的 base64，不带 `=` 填充。
 * 不用 `android.util.Base64`：它在 JVM 单测里是空壳（调用会抛 not-mocked），
 * 也不用 `java.util.Base64`：那个要 API 26。
 */
object Base64Url {
    private const val TABLE = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

    fun encode(bytes: ByteArray): String {
        val sb = StringBuilder((bytes.size + 2) / 3 * 4)
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            val b1 = if (i + 1 < bytes.size) bytes[i + 1].toInt() and 0xFF else 0
            val b2 = if (i + 2 < bytes.size) bytes[i + 2].toInt() and 0xFF else 0
            sb.append(TABLE[b0 ushr 2])
            sb.append(TABLE[((b0 and 0x03) shl 4) or (b1 ushr 4)])
            if (i + 1 < bytes.size) sb.append(TABLE[((b1 and 0x0F) shl 2) or (b2 ushr 6)])
            if (i + 2 < bytes.size) sb.append(TABLE[b2 and 0x3F])
            i += 3
        }
        return sb.toString()
    }

    /** 解不出来返回 null（长度不合法、字符不在表里），调用方按「格式不对」处理。 */
    fun decode(text: String): ByteArray? {
        if (text.isEmpty()) return ByteArray(0)
        if (text.length % 4 == 1) return null
        val out = ArrayList<Byte>(text.length * 3 / 4 + 2)
        var buffer = 0
        var bits = 0
        for (ch in text) {
            val v = TABLE.indexOf(ch)
            if (v < 0) return null
            buffer = (buffer shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.add(((buffer ushr bits) and 0xFF).toByte())
            }
        }
        return out.toByteArray()
    }
}
