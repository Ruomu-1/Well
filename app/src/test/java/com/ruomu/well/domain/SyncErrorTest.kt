package com.ruomu.well.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「同步被拒时要不要重带身份码」的判据。
 *
 * 这条自愈很窄：只该在「服务器不认识这个身份、要求必须有身份码」时触发。
 * 触发错了（比如对「这个身份码已经被别人登记了」也重带），就会变成每 5 秒
 * 重置一次 sentCode 的无效循环——同步一直失败，而用户看到的只是一句重复的报错。
 */
class SyncErrorTest {

    @Test
    fun 服务器要求必须有身份码时要重带() {
        assertTrue(shouldResendCode("身份码格式不对"))
    }

    @Test
    fun 缺身份编号时也要重带() {
        // 服务器对「me 里没有 id」的原文；这条和上一条同属「这份载荷不完整，补齐再来」
        assertTrue(shouldResendCode("身份缺少编号"))
    }

    @Test
    fun 身份码被别人占用时不重带() {
        // 重带同一个码毫无用处，只会每 5 秒重置一次 sentCode
        assertFalse(shouldResendCode("这个身份码已经被别人登记了"))
        // 顺便把其它几条带「身份码」字样的拒绝也钉住：它们都和「少带了码」无关
        assertFalse(shouldResendCode("身份码是 8 位字母或数字"))
        assertFalse(shouldResendCode("这个身份码或密码不对"))
        assertFalse(shouldResendCode(""))
    }
}
