package com.phlox.tvwebbrowser.activity.main

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Ephemeral, device-local event stream. Data comes only from the actual file writer. */
internal class BridgeTransferProgress {
    enum class Stage { RECEIVING, VERIFYING, SAVING }
    data class Snapshot(val id: String, val name: String, val total: Long, val written: Long,
                        val stage: Stage) {
        val percent: Int get() = if (total == 0L) {
            if (stage == Stage.RECEIVING) 0 else 100
        } else (written * 100L / total).toInt().coerceIn(0, 100)
    }
    private val mutable = MutableStateFlow<Snapshot?>(null)
    val state: StateFlow<Snapshot?> = mutable.asStateFlow()

    @Synchronized fun begin(id: String, name: String, total: Long) {
        require(total in 0L..512L * 1024 * 1024)
        mutable.value = Snapshot(id, name, total, 0, Stage.RECEIVING)
    }
    @Synchronized fun written(id: String, bytes: Long) {
        val old = mutable.value ?: return
        if (old.id != id || old.stage != Stage.RECEIVING || bytes !in old.written..old.total) return
        mutable.value = old.copy(written = bytes)
    }
    @Synchronized fun stage(id: String, stage: Stage) {
        val old = mutable.value ?: return
        if (old.id != id || stage.ordinal < old.stage.ordinal || old.written != old.total) return
        mutable.value = old.copy(stage = stage)
    }
    @Synchronized fun finish(id: String) {
        if (mutable.value?.id == id) mutable.value = null
    }
}

/** One receive lane, shared by its foreground UI and optional background service. */
internal object BridgeTransferUi {
    val progress = BridgeTransferProgress()
}
