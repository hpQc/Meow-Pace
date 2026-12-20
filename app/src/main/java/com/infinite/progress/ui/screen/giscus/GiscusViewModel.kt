package com.infinite.progress.ui.screen.giscus

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.infinite.progress.data.DeviceCodeInfo
import com.infinite.progress.data.DeviceTokenResult
import com.infinite.progress.data.GiscusCommentUi
import com.infinite.progress.data.GiscusConfig
import com.infinite.progress.data.GiscusDiscussionRepository
import com.infinite.progress.data.GiscusLoadResult
import com.infinite.progress.data.Settings
import com.infinite.progress.di.ServiceLocator
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private val DISCUSSIONS_NUMBER_REGEX = Regex("/discussions/(\\d+)")

/** 乐观更新时本地临时评论的 id 前缀（静默刷新时用来识别并保留尚未被服务端收录的条目）。 */
private const val LOCAL_COMMENT_ID_PREFIX = "local-"

private val EMPTY_CUSTOM_GISCUS = GiscusConfig(
    repo = "",
    repoId = "",
    category = "",
    categoryId = "",
    mapping = "pathname",
    term = "",
)

/** 留言板页面的四态（纯原生阅读 + 原生发表评论）。 */
sealed interface GiscusUiState {
    /** 正在加载（含配置尚未读取完成的阶段）。 */
    data object Loading : GiscusUiState

    /** 未填写 repo / repoId / categoryId。 */
    data object NotConfigured : GiscusUiState

    /** 成功拉取到留言。 */
    data class Content(
        val discussionUrl: String,
        val totalComments: Int,
        val comments: List<GiscusCommentUi>,
        val discussionId: String? = null,
    ) : GiscusUiState

    /** 讨论尚未创建或暂无评论；[discussionUrl] 用来跳转发表第一条留言。 */
    data class Empty(
        val discussionUrl: String,
        val discussionId: String? = null,
    ) : GiscusUiState

    /** 网络 / 接口 / 配置错误。 */
    data class Failed(val message: String? = null) : GiscusUiState
}

/** 设备码登录弹窗状态。 */
sealed interface DeviceLoginState {
    data object Idle : DeviceLoginState
    data object Requesting : DeviceLoginState

    /** 已拿到设备码，等待用户在浏览器授权。needsClientId=true 表示还没配置 OAuth App。 */
    data class Awaiting(
        val userCode: String,
        val verificationUri: String,
        val interval: Int,
        val needsClientId: Boolean,
    ) : DeviceLoginState

    data class Failed(val message: String?) : DeviceLoginState
}

class GiscusViewModel : ViewModel() {
    private val cfgRepo = ServiceLocator.giscusRepository
    private val settingsRepo = ServiceLocator.settingsRepository
    private val discussionRepo = GiscusDiscussionRepository()

    val config: StateFlow<GiscusConfig?> =
        cfgRepo.config.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val useCustom: StateFlow<Boolean> =
        cfgRepo.useCustom.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val customConfig: StateFlow<GiscusConfig> =
        cfgRepo.customConfig.stateIn(viewModelScope, SharingStarted.Eagerly, EMPTY_CUSTOM_GISCUS)

    val settings: StateFlow<Settings?> =
        settingsRepo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _state = MutableStateFlow<GiscusUiState>(GiscusUiState.Loading)
    val state: StateFlow<GiscusUiState> = _state.asStateFlow()

    private val _deviceLogin = MutableStateFlow<DeviceLoginState>(DeviceLoginState.Idle)
    val deviceLogin: StateFlow<DeviceLoginState> = _deviceLogin.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _sending = MutableStateFlow(false)
    val sending: StateFlow<Boolean> = _sending.asStateFlow()

    private val _replyTo = MutableStateFlow<GiscusCommentUi?>(null)
    val replyTo: StateFlow<GiscusCommentUi?> = _replyTo.asStateFlow()

    /** 已加载过的配置快照：DataStore 重复下发同一配置时避免重复请求。 */
    private var loadedConfig: GiscusConfig? = null
    private var loginJob: Job? = null

    init {
        viewModelScope.launch {
            config.collect { cfg ->
                when {
                    // 设置还没读到：保持 Loading，避免未配置态一闪而过
                    cfg == null -> Unit
                    !cfg.isConfigured() -> {
                        loadedConfig = cfg
                        _state.value = GiscusUiState.NotConfigured
                    }
                    else -> if (cfg != loadedConfig) {
                        loadedConfig = cfg
                        load(cfg)
                    }
                }
            }
        }
    }

    /** 顶栏刷新 / 失败重试。 */
    fun refresh() {
        val cfg = config.value ?: return
        if (!cfg.isConfigured()) {
            _state.value = GiscusUiState.NotConfigured
            return
        }
        load(cfg)
    }

    /** 在内置默认（hpQc/discuss）与自定义槽位之间切换，并自动重新加载对应留言板。 */
    fun switchBoard(useCustom: Boolean) = viewModelScope.launch {
        cfgRepo.setUseCustom(useCustom)
        reloadActiveConfig()
    }

    /** 保存单个自定义槽位配置，并自动重新加载当前生效的留言板。 */
    fun saveCustomBoard(cfg: GiscusConfig) = viewModelScope.launch {
        cfgRepo.saveCustom(cfg)
        reloadActiveConfig()
    }

    private suspend fun reloadActiveConfig() {
        val cfg = cfgRepo.activeConfig.first()
        when {
            !cfg.isConfigured() -> {
                loadedConfig = cfg
                _state.value = GiscusUiState.NotConfigured
            }
            cfg != loadedConfig -> {
                loadedConfig = cfg
                load(cfg)
            }
            else -> Unit
        }
    }

    private fun load(cfg: GiscusConfig) {
        viewModelScope.launch {
            _state.value = GiscusUiState.Loading
            _state.value = when (val result = discussionRepo.load(cfg)) {
                is GiscusLoadResult.Success ->
                    GiscusUiState.Content(
                        result.discussionUrl,
                        result.totalComments,
                        result.comments,
                        result.discussionId,
                    )
                is GiscusLoadResult.Empty -> GiscusUiState.Empty(result.discussionUrl, result.discussionId)
                is GiscusLoadResult.NotFound -> GiscusUiState.Empty(result.fallbackUrl, null)
                is GiscusLoadResult.Error -> GiscusUiState.Failed(result.message)
            }
        }
    }

    /** 用当前已登录用户信息（login / avatarUrl）构建本地临时评论条目（乐观更新用）。 */
    private fun buildLocalComment(body: String): GiscusCommentUi {
        val s = settings.value
        return GiscusCommentUi(
            id = "$LOCAL_COMMENT_ID_PREFIX${System.currentTimeMillis()}",
            login = s?.githubLogin?.takeIf { it.isNotBlank() } ?: "我",
            avatarUrl = s?.githubAvatar.orEmpty(),
            createdAt = java.time.LocalDateTime.now()
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")),
            body = body,
            upvotes = 0,
            isOwner = false,
            url = "",
            reactions = emptyList(),
        )
    }

    /** 乐观更新：发送成功的评论立刻追加进当前 Content 列表；原先是 Empty 就直接切到 Content 并放入这条评论。 */
    private fun appendLocalComment(comment: GiscusCommentUi) {
        _state.update { st ->
            when (st) {
                is GiscusUiState.Content -> st.copy(
                    comments = st.comments + comment,
                    totalComments = st.totalComments + 1,
                )
                is GiscusUiState.Empty -> GiscusUiState.Content(
                    discussionUrl = st.discussionUrl,
                    totalComments = 1,
                    comments = listOf(comment),
                    discussionId = st.discussionId,
                )
                else -> st
            }
        }
    }

    /** 发送成功后的统一收尾：先乐观插入本地评论，再后台静默刷新（不切 Loading，失败不回滚）。 */
    private fun onCommentPosted(cfg: GiscusConfig, body: String) {
        _message.value = "已发送"
        _replyTo.value = null
        appendLocalComment(buildLocalComment(body))
        refreshSilently(cfg)
    }

    /** 静默刷新：不把 _state 切回 Loading；失败 / 暂无数据时不覆盖掉刚发出的本地评论。 */
    private fun refreshSilently(cfg: GiscusConfig) {
        viewModelScope.launch {
            when (val result = discussionRepo.load(cfg)) {
                is GiscusLoadResult.Success -> {
                    val fresh = GiscusUiState.Content(
                        result.discussionUrl,
                        result.totalComments,
                        result.comments,
                        result.discussionId,
                    )
                    // 服务端列表若暂时还没收录刚发的评论，保留本地乐观条目，避免“发完就消失”。
                    val pending = (_state.value as? GiscusUiState.Content)?.comments
                        ?.filter { it.id.startsWith(LOCAL_COMMENT_ID_PREFIX) }
                        .orEmpty()
                    val seen = fresh.comments.map { it.login to it.body }.toSet()
                    val missing = pending.filter { (it.login to it.body) !in seen }
                    _state.value = if (missing.isEmpty()) {
                        fresh
                    } else {
                        fresh.copy(
                            comments = fresh.comments + missing,
                            totalComments = maxOf(fresh.totalComments, fresh.comments.size + missing.size),
                        )
                    }
                }
                is GiscusLoadResult.Empty ->
                    // 服务端暂时还没收录刚发的评论时，不要把本地 Content 覆盖成 Empty。
                    if (_state.value !is GiscusUiState.Content) {
                        _state.value = GiscusUiState.Empty(result.discussionUrl, result.discussionId)
                    }
                is GiscusLoadResult.NotFound ->
                    if (_state.value !is GiscusUiState.Content) {
                        _state.value = GiscusUiState.Empty(result.fallbackUrl, null)
                    }
                is GiscusLoadResult.Error -> Unit // 静默失败：保留当前内容（含刚插入的本地评论）
            }
        }
    }

    fun consumeMessage() {
        _message.value = null
    }

    fun setReplyTo(comment: GiscusCommentUi) {
        _replyTo.value = comment
    }

    fun clearReplyTo() {
        _replyTo.value = null
    }

    // ----- 登录 / 退出 -----

    /**
     * 点击「登录 GitHub」：未配置 Client ID 时弹窗提示去设置填写；否则发起设备码登录。
     * 默认只读浏览使用 giscus 官方服务，无需自备 Client ID；仅 App 内设备码登录发表评论时
     * 才需要用户自行填写自己的 GitHub OAuth App Client ID，所以这里为空时绝不发起请求。
     */
    fun startDeviceLogin() = viewModelScope.launch {
        val clientId = settingsRepo.snapshot().githubOAuthClientId?.trim().orEmpty()
        if (clientId.isBlank()) {
            _deviceLogin.value = DeviceLoginState.Awaiting(
                userCode = "",
                verificationUri = "https://github.com/login/device",
                interval = 5,
                needsClientId = true,
            )
            return@launch
        }
        _deviceLogin.value = DeviceLoginState.Requesting
        val info = discussionRepo.requestDeviceCode(clientId)
        if (info == null) {
            _deviceLogin.value = DeviceLoginState.Failed("无法获取授权码，请检查网络或 OAuth Client ID")
            return@launch
        }
        _deviceLogin.value = DeviceLoginState.Awaiting(
            userCode = info.userCode,
            verificationUri = info.verificationUri,
            interval = info.interval,
            needsClientId = false,
        )
        pollDeviceToken(clientId, info)
    }

    private fun pollDeviceToken(clientId: String, info: DeviceCodeInfo) {
        loginJob?.cancel()
        loginJob = viewModelScope.launch {
            var interval = info.interval.coerceAtLeast(1)
            val deadline = System.currentTimeMillis() + info.expiresIn.coerceAtLeast(60) * 1000L
            while (isActive) {
                delay(interval * 1000L)
                if (System.currentTimeMillis() > deadline) {
                    _deviceLogin.value = DeviceLoginState.Failed("授权已超时，请重试")
                    return@launch
                }
                when (val r = discussionRepo.pollDeviceToken(clientId, info.deviceCode)) {
                    is DeviceTokenResult.Success -> {
                        finishLogin(r.token)
                        return@launch
                    }
                    is DeviceTokenResult.Pending -> Unit
                    is DeviceTokenResult.SlowDown -> interval += 5
                    is DeviceTokenResult.Expired -> {
                        _deviceLogin.value = DeviceLoginState.Failed("授权已过期，请重试")
                        return@launch
                    }
                    is DeviceTokenResult.Denied -> {
                        _deviceLogin.value = DeviceLoginState.Failed("授权被拒绝")
                        return@launch
                    }
                    is DeviceTokenResult.Error -> {
                        _deviceLogin.value = DeviceLoginState.Failed(r.message)
                        return@launch
                    }
                }
            }
        }
    }

    fun cancelDeviceLogin() {
        loginJob?.cancel()
        loginJob = null
        _deviceLogin.value = DeviceLoginState.Idle
    }

    /** 兜底：直接用个人 PAT 绑定（跳过设备码）。 */
    fun bindToken(token: String) = viewModelScope.launch {
        val t = token.trim()
        if (t.isBlank()) return@launch
        _sending.value = true
        val user = discussionRepo.fetchUser(t)
        _sending.value = false
        if (user == null) {
            _message.value = "Token 无效或网络异常"
            return@launch
        }
        settingsRepo.saveGithubAccessToken(t)
        settingsRepo.saveGitHubProfile(user.login, user.name, user.avatarUrl)
        _deviceLogin.value = DeviceLoginState.Idle
        _message.value = "已绑定 @${user.login}"
        val c = config.value
        if (c != null && c.isConfigured()) load(c)
    }

    fun logout() = viewModelScope.launch {
        loginJob?.cancel()
        loginJob = null
        settingsRepo.clearGitHubProfile()
        _replyTo.value = null
        _message.value = "已退出登录"
    }

    // ----- 评论 / 点赞 -----

    fun postComment(text: String, replyTo: GiscusCommentUi?) = viewModelScope.launch {
        val token = settingsRepo.snapshot().githubAccessToken
        if (token.isNullOrBlank()) {
            _message.value = "请先登录 GitHub"
            return@launch
        }
        val cfg = config.value ?: return@launch
        val body = text.trim()
        if (body.isBlank()) return@launch
        val state = _state.value
        val discussionUrl = when (state) {
            is GiscusUiState.Content -> state.discussionUrl
            is GiscusUiState.Empty -> state.discussionUrl
            else -> null
        }
        // Giscus API 若已返回 Discussion Node ID，直接复用，避免再查询失败。
        val knownDiscussionId = when (state) {
            is GiscusUiState.Content -> state.discussionId
            is GiscusUiState.Empty -> state.discussionId
            else -> null
        }
        val hasDiscussionNumber = discussionUrl != null &&
            DISCUSSIONS_NUMBER_REGEX.containsMatchIn(discussionUrl)

        _sending.value = true
        if (!knownDiscussionId.isNullOrBlank() || hasDiscussionNumber) {
            val r = discussionRepo.addComment(
                token = token,
                discussionUrl = discussionUrl.orEmpty(),
                body = body,
                replyToId = replyTo?.id,
                discussionId = knownDiscussionId,
            )
            _sending.value = false
            r.fold(
                onSuccess = {
                    onCommentPosted(cfg, body)
                },
                onFailure = { _message.value = "发送失败：${it.message ?: "网络错误"}" },
            )
        } else if (cfg.repoId.isNotBlank() && cfg.categoryId.isNotBlank()) {
            // 还没有对应 Discussion：先创建讨论（正文只放简短说明），再把用户内容作为首条评论发表。
            // 原因：giscus 公开接口 /api/discussions 只返回 comments，不返回 Discussion body；
            // 若把内容只写进 body，发完刷新仍会显示“还没有留言”。
            val r = discussionRepo.createDiscussion(
                token = token,
                repoId = cfg.repoId,
                categoryId = cfg.categoryId,
                title = cfg.term.ifBlank { "index" },
                body = "由喵步同行 App 创建的留言板讨论",
            )
            r.fold(
                onSuccess = { url ->
                    val posted = discussionRepo.addComment(token, url, body)
                    _sending.value = false
                    posted.fold(
                        onSuccess = {
                            onCommentPosted(cfg, body)
                        },
                        onFailure = { e ->
                            // 讨论已建好：仍然刷新让用户看到新讨论；错误完整透出（含 GraphQL 详情）。
                            _message.value = "讨论已创建，但留言发送失败：${e.message ?: "网络错误"}"
                            load(cfg)
                        },
                    )
                },
                onFailure = {
                    _sending.value = false
                    _message.value = "发送失败：${it.message ?: "网络错误"}"
                },
            )
        } else {
            _sending.value = false
            _message.value = "发送失败：留言板尚未创建讨论，请先配置 repoId 与 categoryId"
        }
    }

    fun toggleReaction(subjectId: String, content: String = "THUMBS_UP") = viewModelScope.launch {
        val token = settingsRepo.snapshot().githubAccessToken
        if (token.isNullOrBlank()) {
            _message.value = "请先登录 GitHub"
            return@launch
        }
        val r = discussionRepo.addReaction(token, subjectId, content)
        r.fold(
            onSuccess = {
                _message.value = if (content == "THUMBS_UP") "已点赞" else "已表态"
                val c = config.value
                if (c != null && c.isConfigured()) load(c)
            },
            onFailure = { _message.value = "表态失败：${it.message ?: "网络错误"}" },
        )
    }

    private suspend fun finishLogin(token: String) {
        val user = discussionRepo.fetchUser(token)
        settingsRepo.saveGithubAccessToken(token)
        if (user != null) settingsRepo.saveGitHubProfile(user.login, user.name, user.avatarUrl)
        _deviceLogin.value = DeviceLoginState.Idle
        _message.value = "已登录 GitHub" + (user?.login?.let { "：@$it" } ?: "")
        val c = config.value
        if (c != null && c.isConfigured()) load(c)
    }
}
