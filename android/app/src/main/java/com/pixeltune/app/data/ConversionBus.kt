package com.pixeltune.app.data

import com.pixeltune.audio.model.Stage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

sealed interface ConversionState {
    data object Idle : ConversionState

    data class Running(
        val conversionId: Long,
        val title: String,
        val stage: Stage,
        val progress: Float,
        val note: String = ""
    ) : ConversionState

    data class Completed(
        val conversionId: Long,
        val title: String,
        val outputPath: String
    ) : ConversionState

    data class Failed(val conversionId: Long?, val message: String) : ConversionState

    data object Cancelled : ConversionState
}

/**
 * 进程内转换状态总线：Service 写，UI 读。
 * 单进程、单任务模型，避免引入额外的 IPC 复杂度。
 */
object ConversionBus {
    private val _state = MutableStateFlow<ConversionState>(ConversionState.Idle)
    val state: StateFlow<ConversionState> = _state

    fun set(value: ConversionState) {
        _state.value = value
    }

    fun reset() {
        _state.value = ConversionState.Idle
    }
}
