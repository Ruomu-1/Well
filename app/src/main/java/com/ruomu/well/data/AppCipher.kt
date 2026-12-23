package com.ruomu.well.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 落盘加密：token、密码散列、手机号、身份码这些「凭据类」字段在写进
 * SharedPreferences 之前，用 AndroidKeyStore 里的 AES-256-GCM 密钥包一层。
 *
 * 为什么只包字段、不包整份 JSON：整份加密后一旦密钥损毁（keystore 异常、恢复出厂），
 * 任务和打卡会跟着一起变砖；只包凭据字段的话，最坏情况是「要重新登录一次」，
 * 任务数据毫发无损。密钥放在 AndroidKeyStore 里，root 掉设备也导不出密钥本体
 * （对照：明文存的话，`allowBackup=false` 挡得住云端备份，挡不住物理取证）。
 *
 * **失败一律退回明文，绝不丢数据**：
 * - [encrypt] 拿不到密钥（个别设备的 keystore 不可用）返回 null，调用方照旧存明文；
 * - [decrypt] 认不出前缀（老版本存下的明文）原样返回，下次写盘自动升级成密文；
 * - [decrypt] 认得前缀但解不开（密钥真的没了）返回 null，调用方把该字段当「没有」——
 *   token 没了 = 重新登录；密码散列没了 = 重输一次密码。而且这些字段用的是同一把钥匙，
 *   要丢一起丢，客户端整个落到「未登录」状态，不会出现「token 还能用、密码却被清空」
 *   这种半吊子组合。
 *
 * 格式：`enc.v1.<IV 的 base64url>.<密文的 base64url>`，IV 每次由 Cipher 随机生成。
 * 编码用 [Base64Url]：它在 JVM 单测里也能跑（`android.util.Base64` 是空壳）。
 *
 * 纯 Android 类都在 `runCatching` 里：JVM 单测里 keystore 全是桩（调用会抛 not-mocked），
 * 于是 [encrypt] 返回 null、[decrypt] 对密文格式返回 null——正好把「不可用时的降级行为」测住。
 */
object AppCipher {

    private const val KEY_ALIAS = "well_master_v1"
    private const val PREFIX = "enc.v1."

    /** 密钥拿到过一次就留在内存里：keystore 的 `getKey` 每次都跨进程，高频写盘时省一遍。 */
    @Volatile
    private var cachedKey: SecretKey? = null

    /** keystore 真不可用（第一次取就抛异常）就记住，别每次写盘都白白撞一遍。 */
    @Volatile
    private var broken = false

    /**
     * 明文 → 密文串。拿不到密钥返回 null（调用方存明文）。空串原样返回，没必要包一层。
     */
    fun encrypt(plain: String): String? {
        if (plain.isEmpty()) return plain
        val key = key() ?: return null
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            // GCM 模式 init 后 IV 由 Cipher 自己随机生成（默认 12 字节），从 cipher.iv 取回来一并存
            val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            PREFIX + Base64Url.encode(cipher.iv) + "." + Base64Url.encode(ct)
        }.getOrNull()
    }

    /**
     * 密文串 → 明文。不是本格式的（老版本存的明文）原样返回；认得格式但解不开返回 null。
     */
    fun decrypt(raw: String): String? {
        if (!raw.startsWith(PREFIX)) return raw
        val parts = raw.substring(PREFIX.length).split('.')
        if (parts.size != 2) return null
        val iv = Base64Url.decode(parts[0]) ?: return null
        val ct = Base64Url.decode(parts[1]) ?: return null
        if (iv.isEmpty() || ct.isEmpty()) return null
        val key = key() ?: return null
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        }.getOrNull()
    }

    /** 取密钥：先看内存缓存，再查 keystore，没有就生成一把并留在 keystore 里。 */
    @Synchronized
    private fun key(): SecretKey? {
        if (broken) return null
        cachedKey?.let { return it }
        val found = runCatching {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (ks.getKey(KEY_ALIAS, null) as? SecretKey) ?: generateKey()
        }.getOrNull()
        if (found == null) broken = true else cachedKey = found
        return found
    }

    private fun generateKey(): SecretKey {
        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        kg.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return kg.generateKey()
    }
}
