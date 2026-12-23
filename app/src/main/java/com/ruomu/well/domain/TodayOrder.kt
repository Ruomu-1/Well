package com.ruomu.well.domain

/**
 * 今日页三栏（每天要做的 / 今日待办 / 以后要做）的排序：未完成在前，已完成沉底。
 *
 * 带「原位停顿」：刚点完的任务已经落库算完成（概览卡、积分当场更新），
 * 但它的 id 还在 [heldIds] 里时，排序上仍当未完成看待，留在原来的位置让用户先看清
 * 勾选、变淡、删除线；停顿结束（从 [heldIds] 移除）后才沉到已完成区末尾。
 *
 * 规则：
 *  - 未完成（含 [heldIds] 里刚点完的）：保持 [rows] 给的顺序。调用方已经把 [rows] 按栏内
 *    原本的顺序排好（每天按创建时间、待办按到期日），所以停顿中的任务就停在它原来的位置；
 *  - 已完成且不在 [heldIds]：按 [doneAt] 升序（打卡先后），刚打完的排最末。
 *
 * [heldIds] 传空集合时，结果与旧版（未完成在前 + 已完成按打卡时间沉底）完全一致。
 */
fun <T> orderTodayRows(
    rows: List<T>,
    heldIds: Set<String> = emptySet(),
    idOf: (T) -> String,
    isDone: (T) -> Boolean,
    doneAt: (T) -> String,
): List<T> {
    val pending = ArrayList<T>(rows.size)
    val finished = ArrayList<T>(rows.size)
    for (row in rows) {
        if (!isDone(row) || idOf(row) in heldIds) pending.add(row) else finished.add(row)
    }
    // 稳定排序：同一时刻完成的保持在 [rows] 里的先后
    finished.sortBy(doneAt)
    pending.addAll(finished)
    return pending
}
