package com.ruomu.well.data

import android.content.Context
import com.ruomu.well.domain.pomoAdvance
import com.ruomu.well.domain.todayStr
import java.util.Date

/**
 * 番茄钟「到点就推进」的唯一入口。
 *
 * 前台服务每秒调一次、界面在自己的循环里也调一次——两边都走这里，
 * 避免「服务算一遍、界面再算一遍」算成两个番茄。
 * [pomoAdvance] 自身是幂等的：走完一次后 running=false，第二次调用直接返回原状态。
 */
object PomodoroEngine {

    /** 读盘 → 到点就推进 → 需要时写回。返回 (当前状态, 这一次是不是刚好走完)。 */
    fun advance(context: Context, now: Long = System.currentTimeMillis()): Pair<Pomo, Boolean> {
        val p = WellStore.loadPomo(context)
        val (next, finished) = pomoAdvance(p, now, todayStr(Date(now)))
        if (finished) {
            WellStore.savePomo(context, next)
            // 谁先发现到点，谁负责响一次。只在这里调，服务与界面的循环就不会互相「以为对方响过了」
            PomodoroNotify.finished(context, next)
        }
        return next to finished
    }
}
