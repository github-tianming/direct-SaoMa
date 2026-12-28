package com.saoma.quickwheel.data.repo

import com.saoma.quickwheel.data.model.Entry
import com.saoma.quickwheel.scanner.MergePlan

/** 扫描结果落库入口（[EntryRepository] 实现；测试可用假实现）。 */
interface ScanResultSink {
    suspend fun applyScan(scanned: List<Entry>): MergePlan
}
