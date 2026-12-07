package com.infinite.progress.ui.screen.omikuji

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.infinite.progress.data.model.OmikujiDraw
import com.infinite.progress.di.ServiceLocator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class OmikujiUiState(
    /** 本次抽到的签（单抽 1 张，十连 10 张）。 */
    val current: List<OmikujiDraw> = emptyList(),
    val history: List<OmikujiDraw> = emptyList(),
    val batchMode: Boolean = false,
    val loading: Boolean = true,
    /** 每次抽签自增：让界面只在"新结果"时弹窗，而不是每次进页面都弹。 */
    val drawSeq: Int = 0,
)

/**
 * 每日抽签（v0.4.5 3D 版）：抽签/权重/保底逻辑在 Rust，
 * 这里只负责调度、历史刷新与设置。
 */
class OmikujiViewModel : ViewModel() {
    private val repo = ServiceLocator.omikujiRepository
    private val settingsRepo = ServiceLocator.settingsRepository
    private val _ui = MutableStateFlow(OmikujiUiState())
    val ui: StateFlow<OmikujiUiState> = _ui.asStateFlow()

    init {
        refresh()
    }

    fun refresh() = viewModelScope.launch {
        val history = repo.list(100)
        _ui.update { it.copy(history = history, loading = false) }
    }

    /** count = 1 单抽，10 十连。 */
    fun draw(count: Int) = viewModelScope.launch {
        val s = settingsRepo.snapshot()
        val (draws, nextPity) = repo.draw(count, s.omikujiPity, s.omikujiPityThreshold)
        if (draws.isNotEmpty()) settingsRepo.setOmikujiPity(nextPity)
        val history = repo.list(100)
        _ui.update {
            it.copy(
                current = draws,
                batchMode = count > 1,
                history = history,
                drawSeq = it.drawSeq + 1,
            )
        }
    }

    fun clearHistory() = viewModelScope.launch {
        repo.clear()
        _ui.update { it.copy(history = emptyList(), current = emptyList()) }
    }

    fun setThreshold(v: Int) = viewModelScope.launch {
        settingsRepo.setOmikujiThreshold(v.coerceIn(0, 20))
    }

    fun setSound(v: Boolean) = viewModelScope.launch { settingsRepo.setOmikujiSound(v) }
    fun setVibrate(v: Boolean) = viewModelScope.launch { settingsRepo.setOmikujiVibrate(v) }
}
