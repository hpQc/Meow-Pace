package com.infinite.progress.ui.screen.metronome

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.infinite.progress.data.PracticeSummary
import com.infinite.progress.data.model.DayActivity
import com.infinite.progress.di.ServiceLocator
import com.infinite.progress.util.DateUtils
import com.infinite.progress.util.IslandNotification
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.temporal.ChronoUnit

data class MetronomeUiState(
    val bpm: Int = 100,
    /** 拍号分子（每小节几拍）。 */
    val beats: Int = 4,
    /** 拍号分母（以几分音符为一拍）：4 / 8 / 16。 */
    val noteValue: Int = 4,
    /** 每拍细分：1 = 不细分，2 = 八分，3 = 三连音，4 = 十六分。 */
    val subdivision: Int = 1,
    val running: Boolean = false,
    val currentBeat: Int = -1,
    val currentSub: Int = 0,
    val summary: PracticeSummary = PracticeSummary(),
    val days: List<DayActivity> = emptyList(),
    val year: Int = DateUtils.logicalTodayDate().year,
) {
    val signature: String get() = "$beats/$noteValue"

    /** 陪伴天数：从首次练习那天算起（含当天）。 */
    val companionDays: Long
        get() = summary.firstDate?.let {
            runCatching { ChronoUnit.DAYS.between(LocalDate.parse(it), DateUtils.logicalTodayDate()) + 1 }.getOrNull()
        } ?: 0L

    val totalMinutes: Long get() = summary.totalSeconds / 60
}

class MetronomeViewModel : ViewModel() {
    private val practice = ServiceLocator.practiceRepository
    private val settingsRepo = ServiceLocator.settingsRepository
    private val engine = MetronomeEngine()

    private val _ui = MutableStateFlow(MetronomeUiState())
    val ui: StateFlow<MetronomeUiState> = _ui.asStateFlow()

    /**
     * 拍点单独一条流：只在"拍"变化时更新。
     * 若把 currentBeat 塞进 ui，每次 tick（最高 300bpm×4 细分 = 20 次/秒）都会让整页重组，
     * 圆盘、拍号、统计、热力图全部跟着重算 —— 这是之前"偶尔有点卡喵"的主要原因之一。
     */
    private val _beat = MutableStateFlow(-1)
    val beat: StateFlow<Int> = _beat.asStateFlow()

    /**
     * 本次练习计时（秒）：单独一条流，只让控制栏里的 mm:ss 重组，
     * 不把每秒钟的刷新扩散到圆盘 / 热力图。
     */
    private val _elapsedSec = MutableStateFlow(0)
    val elapsedSec: StateFlow<Int> = _elapsedSec.asStateFlow()

    private var sessionStartMs: Long = 0
    /** 当前这一段的单调时钟起点；0 表示当前没有在计时（未运行）。 */
    private var segmentStartRealtimeMs: Long = 0
    /** 暂停时已累计的秒数：暂停 / 继续都不会归零，只有「重置」才清空。 */
    private var accumulatedSec: Int = 0
    private var timerJob: Job? = null
    private var tapTimes = mutableListOf<Long>()
    /** 节拍器是否已上灵动岛（开始播放后为 true，重置 / 停止后为 false）。 */
    private var islandVisible = false

    init {
        islandRef = java.lang.ref.WeakReference(this)
        engine.onTick = { beat, _, _ -> _beat.value = beat }
        // 恢复上次的设定
        viewModelScope.launch {
            val s = settingsRepo.snapshot()
            _ui.update {
                it.copy(
                    bpm = s.metronomeBpm,
                    beats = s.metronomeBeats,
                    noteValue = s.metronomeNoteValue,
                    subdivision = s.metronomeSubdivision,
                )
            }
            pushConfig()
        }
        pushConfig()
        loadStats()
    }

    private fun pushConfig() {
        engine.configure(_ui.value.bpm, _ui.value.beats, _ui.value.subdivision)
    }

    private fun persist() {
        val s = _ui.value
        viewModelScope.launch {
            settingsRepo.saveMetronome(s.bpm, s.beats, s.noteValue, s.subdivision)
        }
    }

    fun setBpm(v: Int) {
        val clamped = v.coerceIn(20, 300)
        if (clamped == _ui.value.bpm) return
        _ui.update { it.copy(bpm = clamped) }
        pushConfig()
        syncMetronomeIsland()
    }

    fun nudgeBpm(delta: Int) {
        setBpm(_ui.value.bpm + delta)
        persist()
    }

    /** 拖动分段调盘结束时落盘一次 BPM（拖动过程中只更新引擎，避免频繁写 DataStore）。 */
    fun commitBpm() {
        persist()
    }

    fun setSignature(beats: Int, noteValue: Int) {
        _ui.update { it.copy(beats = beats.coerceIn(1, 16), noteValue = noteValue) }
        pushConfig()
        persist()
        syncMetronomeIsland()
    }

    fun setSubdivision(v: Int) {
        _ui.update { it.copy(subdivision = v.coerceIn(1, 6)) }
        pushConfig()
        persist()
        syncMetronomeIsland()
    }

    /** 连续点击求平均间隔 → BPM。 */
    fun tapTempo() {
        val now = System.currentTimeMillis()
        tapTimes.add(now)
        if (tapTimes.size > 6) tapTimes.removeAt(0)
        if (tapTimes.size >= 2) {
            val spans = tapTimes.zipWithNext { a, b -> b - a }.filter { it in 200..3000 }
            if (spans.isNotEmpty()) {
                val avg = spans.average()
                setBpm((60_000.0 / avg).toInt())
                persist()
            }
        }
    }

    fun toggle() {
        if (_ui.value.running) pause() else play()
    }

    /**
     * 叉形按钮 = 重置：停止并落盘（或按需结算本次练习时长）后把计时归 00:00，
     * 同时清空暂停期间保留的累计秒数。
     */
    fun stop() {
        if (_ui.value.running) pause()
        accumulatedSec = 0
        segmentStartRealtimeMs = 0
        _elapsedSec.value = 0
        _beat.value = -1
        _ui.update { it.copy(running = false) }
        islandVisible = false
        runCatching {
            IslandNotification.cancelLive(ServiceLocator.appContext, IslandNotification.ID_METRONOME)
        }
    }

    /** 切到别的模式时调用，避免节拍器在后台一直响（只暂停，累计秒数保留）。 */
    fun stopIfRunning() {
        if (_ui.value.running) pause()
    }

    private fun play() {
        pushConfig()
        engine.start(viewModelScope)
        // 继续：在已累计的时长上接着算，不再从 0 开始
        sessionStartMs = System.currentTimeMillis()
        segmentStartRealtimeMs = SystemClock.elapsedRealtime()
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            while (isActive) {
                delay(250)
                val sec = accumulatedSec +
                    ((SystemClock.elapsedRealtime() - segmentStartRealtimeMs) / 1000L).toInt()
                if (sec != _elapsedSec.value) _elapsedSec.value = sec
            }
        }
        _ui.update { it.copy(running = true) }
        islandVisible = true
        syncMetronomeIsland()
        persist()
    }

    private fun pause() {
        engine.stop()
        timerJob?.cancel()
        timerJob = null
        // 把当前这一段并入累计：暂停后 mm:ss 停住、不归零；再点播放从这里继续累加
        if (segmentStartRealtimeMs != 0L) {
            accumulatedSec += ((SystemClock.elapsedRealtime() - segmentStartRealtimeMs) / 1000L).toInt()
            segmentStartRealtimeMs = 0
            _elapsedSec.value = accumulatedSec
        }
        flushSession()
        _beat.value = -1
        _ui.update { it.copy(running = false) }
        syncMetronomeIsland()
        loadStats()
    }

    /**
     * 灵动岛实时活动（id 1003）：只在开始 / 暂停 / 改 BPM / 改拍号这些离散事件里调用一次。
     * **绝不在 [MetronomeEngine.onTick] 的每拍回调里调用**（那会把通知刷成 20 次/秒）。
     */
    private fun syncMetronomeIsland() {
        if (!islandVisible) return
        val ctx = runCatching { ServiceLocator.appContext }.getOrNull() ?: return
        val s = _ui.value
        runCatching {
            val enabled = ServiceLocator.settingsRepository.cached.islandEnabled
            if (!enabled) {
                IslandNotification.cancelLive(ctx, IslandNotification.ID_METRONOME)
            } else {
                IslandNotification.showMetronome(ctx, s.bpm, s.signature, s.running)
            }
        }
    }

    private fun flushSession() {
        if (sessionStartMs == 0L) return
        val seconds = ((System.currentTimeMillis() - sessionStartMs) / 1000).toInt()
        sessionStartMs = 0
        if (seconds <= 0) return
        viewModelScope.launch { practice.log(seconds) }
    }

    private fun loadStats() {
        viewModelScope.launch {
            val s = practice.summary()
            val d = practice.days(_ui.value.year)
            _ui.update { it.copy(summary = s, days = d) }
        }
    }

    fun refresh() = loadStats()

    override fun onCleared() {
        timerJob?.cancel()
        timerJob = null
        flushSession()
        if (!_ui.value.running) {
            runCatching {
                IslandNotification.cancelLive(ServiceLocator.appContext, IslandNotification.ID_METRONOME)
            }
        }
        if (islandRef?.get() === this) islandRef = null
        engine.release()
        super.onCleared()
    }

    companion object {
        /** 灵动岛「播放 / 暂停」Action 的进程内入口：弱引用当前活跃 ViewModel，不阻止回收。 */
        private var islandRef: java.lang.ref.WeakReference<MetronomeViewModel>? = null

        fun toggleFromIsland(): Boolean {
            val vm = islandRef?.get() ?: return false
            vm.toggle()
            return true
        }
    }
}
