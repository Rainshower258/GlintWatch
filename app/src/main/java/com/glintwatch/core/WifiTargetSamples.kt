package com.glintwatch.core

/** ScanResult.timestamp 使用自开机以来的微秒数。重复读取系统缓存不能续期。 */
class WifiTargetSamples {
    enum class Status { NEW, UNCHANGED, EXPIRED }

    private var lastSeenUs = 0L

    fun check(seenUs: Long, nowUs: Long): Status {
        if (seenUs <= 0 || seenUs > nowUs || nowUs - seenUs >= FRESH_US || seenUs < lastSeenUs) {
            return Status.EXPIRED
        }
        if (seenUs == lastSeenUs) return Status.UNCHANGED
        lastSeenUs = seenUs
        return Status.NEW
    }

    companion object {
        const val FRESH_US = 5_000_000L
    }
}
