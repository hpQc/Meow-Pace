@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package com.infinite.progress.ui.screen.giscus

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.infinite.progress.data.GiscusCommentUi
import com.infinite.progress.data.GiscusConfig
import com.infinite.progress.data.GiscusReactionUi
import com.infinite.progress.ui.component.ContainerTransformOverlay
import com.infinite.progress.ui.icons.AppIcons

/**
 * GitHub 留言板：纯原生 Jetpack Compose Material 3，彻底移除 WebView / AndroidView。
 *
 * 阅读端用 OkHttp 拉 giscus 公开接口；登录走 GitHub OAuth 设备码流程（页内弹窗授权），
 * 登录后可在底部输入栏直接发表评论、点击某条评论回复、点赞；全程无需跳浏览器（除授权那一下）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GiscusScreen(onBack: () -> Unit, vm: GiscusViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val cfg by vm.config.collectAsStateWithLifecycle(initialValue = null)
    val useCustom by vm.useCustom.collectAsStateWithLifecycle()
    val customConfig by vm.customConfig.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle(initialValue = null)
    val device by vm.deviceLogin.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val sending by vm.sending.collectAsStateWithLifecycle()
    val replyTo by vm.replyTo.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val snackbar = remember { SnackbarHostState() }
    var boardSwitchOpen by remember { mutableStateOf(false) }
    var boardSwitchBounds by remember { mutableStateOf(Rect.Zero) }

    LaunchedEffect(message) {
        message?.let {
            // GraphQL 权限/校验错误可能较长：用 Long + 可手动关闭，确保完整错误信息能看清。
            snackbar.showSnackbar(
                message = it,
                withDismissAction = true,
                duration = SnackbarDuration.Long,
            )
            vm.consumeMessage()
        }
    }

    val configured = cfg?.isConfigured() == true
    val repoFallbackUrl = remember(cfg) {
        cfg?.repo?.takeIf { it.isNotBlank() }?.let { repo ->
            "https://github.com/${repo.trim().trimEnd('/')}/discussions"
        } ?: "https://github.com"
    }
    val openTarget = when (val s = state) {
        is GiscusUiState.Content -> s.discussionUrl
        is GiscusUiState.Empty -> s.discussionUrl
        else -> repoFallbackUrl
    }

    val loggedIn = !settings?.githubLogin.isNullOrBlank()

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        // 默认 contentWindowInsets 不含 IME：这里用 safeDrawing 覆盖（含 systemBars / cutout / ime），
        // 内容列再用 consumeWindowInsets(pad) 消费已用过的内边距，最后叠 imePadding()，
        // 这样键盘弹出时既不会与 padding(pad) 叠加，也不会把输入栏遮在键盘下面。
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("GitHub 留言板") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(AppIcons.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(
                        onClick = { boardSwitchOpen = true },
                        modifier = Modifier.onGloballyPositioned { boardSwitchBounds = it.boundsInRoot() },
                    ) {
                        Icon(AppIcons.Settings, contentDescription = "切换留言板")
                    }
                    IconButton(enabled = configured, onClick = { vm.refresh() }) {
                        Icon(AppIcons.Refresh, contentDescription = "刷新")
                    }
                    IconButton(
                        enabled = configured,
                        onClick = { openUrl(context, openTarget) },
                    ) {
                        Icon(AppIcons.GitHub, contentDescription = "在浏览器中打开")
                    }
                },
            )
        },
    ) { pad ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .consumeWindowInsets(pad)
                .imePadding(),
        ) {
            AccountHeader(
                login = settings?.githubLogin,
                name = settings?.githubName,
                avatar = settings?.githubAvatar,
                oauthConfigured = !settings?.githubOAuthClientId.isNullOrBlank(),
                onLogin = vm::startDeviceLogin,
                onLogout = vm::logout,
            )
            Box(Modifier.fillMaxWidth().weight(1f)) {
                when (val s = state) {
                    is GiscusUiState.Loading -> LoadingState(Modifier.align(Alignment.Center))

                    is GiscusUiState.NotConfigured -> StateArea {
                        StateCard(
                            icon = AppIcons.Message,
                            title = "尚未配置 GitHub 留言板",
                            subtitle = "请前往「更多 → 设置」填写仓库（repo）、repoId 与 categoryId 后即可使用",
                        )
                    }

                    is GiscusUiState.Failed -> StateArea {
                        StateCard(
                            icon = AppIcons.Info,
                            title = "留言板暂时无法加载",
                            subtitle = "请检查网络连接或留言板仓库配置后重试",
                            actionLabel = "重新加载",
                            onAction = { vm.refresh() },
                        )
                    }

                    is GiscusUiState.Empty -> StateArea {
                        StateCard(
                            icon = AppIcons.Message,
                            title = "还没有留言",
                            subtitle = "成为第一个在 GitHub 留言板发言的人吧",
                            actionLabel = "去 GitHub 发表评论",
                            onAction = { openUrl(context, s.discussionUrl) },
                        )
                    }

                    is GiscusUiState.Content -> ContentList(
                        state = s,
                        onOpen = { openUrl(context, s.discussionUrl) },
                        onReply = { vm.setReplyTo(it) },
                        onReact = { id, key -> vm.toggleReaction(id, key) },
                    )
                }
            }
            if (state is GiscusUiState.Content || state is GiscusUiState.Empty) {
                CommentComposer(
                    replyTo = replyTo,
                    sending = sending,
                    loggedIn = loggedIn,
                    oauthConfigured = !settings?.githubOAuthClientId.isNullOrBlank(),
                    onSend = { text, target -> vm.postComment(text, target) },
                    onCancelReply = vm::clearReplyTo,
                    onLogin = vm::startDeviceLogin,
                )
            }
        }
    }

    when (val d = device) {
        is DeviceLoginState.Awaiting -> DeviceLoginDialog(
            state = d,
            onCopyAndOpen = {
                if (d.userCode.isNotBlank()) clipboard.setText(AnnotatedString(d.userCode))
                openUrl(context, d.verificationUri)
            },
            onBindToken = { vm.bindToken(it) },
            onRetry = {
                vm.cancelDeviceLogin()
                vm.startDeviceLogin()
            },
            onDismiss = { vm.cancelDeviceLogin() },
        )
        is DeviceLoginState.Failed -> DeviceLoginDialog(
            state = d,
            onCopyAndOpen = {},
            onBindToken = { vm.bindToken(it) },
            onRetry = { vm.startDeviceLogin() },
            onDismiss = { vm.cancelDeviceLogin() },
        )
        is DeviceLoginState.Requesting -> DeviceLoginDialog(
            state = d,
            onCopyAndOpen = {},
            onBindToken = { vm.bindToken(it) },
            onRetry = {},
            onDismiss = { vm.cancelDeviceLogin() },
        )
        else -> Unit
    }

    if (boardSwitchOpen) {
        BoardSwitchDialog(
            origin = boardSwitchBounds,
            useCustom = useCustom,
            custom = customConfig,
            onSwitch = { vm.switchBoard(it) },
            onSave = { vm.saveCustomBoard(it) },
            onDismiss = { boardSwitchOpen = false },
        )
    }
}

/** 顶部账号条：未登录时显示登录引导；已登录展示头像 / 昵称与「退出登录」。 */
@Composable
private fun AccountHeader(
    login: String?,
    name: String?,
    avatar: String?,
    oauthConfigured: Boolean,
    onLogin: () -> Unit,
    onLogout: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (login.isNullOrBlank()) {
                Icon(
                    AppIcons.GitHub,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("用 GitHub 登录后可点赞 / 评论 / 回复", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        if (oauthConfigured) {
                            "设备码授权，全程无需 WebView"
                        } else {
                            "未配置 Client ID：默认只读浏览无需；设备码登录需到「设置 → GitHub 留言板」填写自己的 OAuth App Client ID"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Button(onClick = onLogin, shape = RoundedCornerShape(50)) { Text("登录 GitHub") }
            } else {
                Avatar(login = login, url = avatar.orEmpty(), size = 34.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        name?.takeIf { it.isNotBlank() } ?: "@$login",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "@$login",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = onLogout) {
                    Text("退出登录", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun ContentList(
    state: GiscusUiState.Content,
    onOpen: () -> Unit,
    onReply: (GiscusCommentUi) -> Unit,
    onReact: (String, String) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        ContentStatsBar(total = state.totalComments, onOpen = onOpen)
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
        ) {
            items(state.comments, key = { it.id }) { comment ->
                CommentThread(comment = comment, onReply = onReply, onReact = onReact)
            }
        }
    }
}

/** 顶部紧凑统计栏：留言数 + 排序提示 + 在 GitHub 查看讨论的紧凑入口（不再占用大块视野）。 */
@Composable
private fun ContentStatsBar(total: Int, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "共 $total 条留言",
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
        )
        Spacer(Modifier.width(8.dp))
        Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Text(
                "按时间排序",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
        Spacer(Modifier.weight(1f))
        TextButton(onClick = onOpen, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
            Icon(AppIcons.GitHub, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("在 GitHub 查看讨论", style = MaterialTheme.typography.labelSmall)
        }
    }
}

/** 单条评论 + 其下缩进展示的回复列表（左侧竖向时间线引导线）。 */
@Composable
private fun CommentThread(
    comment: GiscusCommentUi,
    onReply: (GiscusCommentUi) -> Unit,
    onReact: (String, String) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        CommentCard(
            comment = comment,
            isReply = false,
            onReply = { onReply(comment) },
            onReact = { key -> onReact(comment.id, key) },
        )
        comment.replies.forEach { reply ->
            Spacer(Modifier.height(6.dp))
            Row(
                Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min).padding(start = 10.dp),
            ) {
                // 竖向时间线：从上下方向把回复串成一条线，标示层级关系。
                Box(
                    Modifier.width(18.dp).fillMaxHeight(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Box(
                        Modifier
                            .width(2.dp)
                            .fillMaxHeight()
                            .background(
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f),
                                RoundedCornerShape(1.dp),
                            ),
                    )
                }
                Box(Modifier.weight(1f)) {
                    CommentCard(
                        comment = reply,
                        isReply = true,
                        // 回复「回复」时统一挂到顶层评论下（GitHub 只允许回复顶层评论）
                        onReply = { onReply(comment) },
                        onReact = { key -> onReact(reply.id, key) },
                    )
                }
            }
        }
    }
}

@Composable
private fun CommentCard(
    comment: GiscusCommentUi,
    isReply: Boolean,
    onReply: () -> Unit,
    onReact: (String) -> Unit,
) {
    var showReactionPicker by remember(comment.id) { mutableStateOf(false) }
    ElevatedCard(
        shape = RoundedCornerShape(if (isReply) 16.dp else 20.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = if (isReply) {
                MaterialTheme.colorScheme.surfaceContainerHigh
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(
                    login = comment.login,
                    url = comment.avatarUrl,
                    size = if (isReply) 28.dp else 34.dp,
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            comment.login,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (comment.isOwner) {
                            Spacer(Modifier.width(6.dp))
                            OwnerBadge()
                        }
                    }
                    Text(
                        comment.createdAt,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (comment.body.isNotBlank()) {
                Text(
                    comment.body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                ReactionRow(
                    upvotes = comment.upvotes,
                    reactions = comment.reactions,
                    onReact = onReact,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onReply, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("回复", style = MaterialTheme.typography.labelSmall)
                }
                AddReactionButton(
                    expanded = showReactionPicker,
                    onClick = { showReactionPicker = !showReactionPicker },
                )
            }
            if (showReactionPicker) {
                ReactionPicker(
                    onPick = { key ->
                        onReact(key)
                        showReactionPicker = false
                    },
                )
            }
        }
    }
}

/** 原版 GitHub/Giscus 风格的「笑脸 + 加号」表态按钮。 */
@Composable
private fun AddReactionButton(
    expanded: Boolean,
    onClick: () -> Unit,
) {
    val iconColor = if (expanded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    val bgColor = if (expanded) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f) else Color.Transparent
    val borderColor = if (expanded) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = bgColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .size(28.dp)
            .semantics { contentDescription = if (expanded) "收起表态" else "添加表态" },
    ) {
        Canvas(Modifier.fillMaxSize().padding(5.dp)) {
            val s = size.minDimension
            val stroke = s * 0.105f
            val cx = s * 0.45f
            val cy = s * 0.54f
            val r = s * 0.37f
            // 笑脸圆环
            drawCircle(
                color = iconColor,
                radius = r,
                center = Offset(cx, cy),
                style = Stroke(width = stroke),
            )
            // 左眼 / 右眼
            drawCircle(iconColor, radius = s * 0.055f, center = Offset(cx - r * 0.36f, cy - r * 0.20f))
            drawCircle(iconColor, radius = s * 0.055f, center = Offset(cx + r * 0.36f, cy - r * 0.20f))
            // 微笑弧线
            drawArc(
                color = iconColor,
                startAngle = 20f,
                sweepAngle = 140f,
                useCenter = false,
                topLeft = Offset(cx - r * 0.46f, cy - r * 0.14f),
                size = Size(r * 0.92f, r * 0.68f),
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            // 右上角小加号（带浅底描边避免与圆环粘连）
            val px = s * 0.80f
            val py = s * 0.20f
            val arm = s * 0.14f
            drawLine(iconColor, Offset(px - arm, py), Offset(px + arm, py), strokeWidth = stroke, cap = StrokeCap.Round)
            drawLine(iconColor, Offset(px, py - arm), Offset(px, py + arm), strokeWidth = stroke, cap = StrokeCap.Round)
        }
    }
}

/** GitHub 的 8 种 Reaction：emoji ↔ GraphQL ReactionContent 的对应表。 */
private data class ReactionOption(val emoji: String, val key: String, val label: String)

private val GITHUB_REACTION_OPTIONS = listOf(
    ReactionOption("👍", "THUMBS_UP", "赞"),
    ReactionOption("👎", "THUMBS_DOWN", "踩"),
    ReactionOption("😄", "LAUGH", "笑"),
    ReactionOption("🎉", "HOORAY", "庆祝"),
    ReactionOption("😕", "CONFUSED", "疑惑"),
    ReactionOption("❤️", "HEART", "爱心"),
    ReactionOption("🚀", "ROCKET", "火箭"),
    ReactionOption("👀", "EYES", "关注"),
)

private val REACTION_EMOJI_TO_KEY: Map<String, String> =
    GITHUB_REACTION_OPTIONS.associate { it.emoji to it.key }

/** 8 种 GitHub Reactions 选择条：点选后调用 vm.toggleReaction(comment.id, reactionKey)。 */
@Composable
private fun ReactionPicker(onPick: (String) -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            GITHUB_REACTION_OPTIONS.forEach { option ->
                Text(
                    option.emoji,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { onPick(option.key) }
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                        .semantics { contentDescription = "表态：${option.label}" },
                )
            }
        }
    }
}

/** 纯 Compose 圆形首字母头像；若头像可加载则叠加 Coil 图片（项目已内置 Coil，无新增依赖）。 */
@Composable
private fun Avatar(login: String, url: String, size: Dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            login.take(1).uppercase().ifBlank { "?" },
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        if (url.isNotBlank()) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(CircleShape),
            )
        }
    }
}

@Composable
private fun OwnerBadge() {
    Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.secondaryContainer) {
        Text(
            "作者",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
        )
    }
}

/** Reactions 统计 Chip 行：把 👍 点赞数与各表情 Reactions 合并去重展示，点击 Chip 可直接表态。 */
@Composable
private fun ReactionRow(
    upvotes: Int,
    reactions: List<GiscusReactionUi>,
    onReact: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val chips = remember(upvotes, reactions) {
        val list = reactions.toMutableList()
        if (upvotes > 0) {
            val idx = list.indexOfFirst { it.emoji == "👍" }
            if (idx >= 0) {
                if (list[idx].count < upvotes) list[idx] = GiscusReactionUi("👍", upvotes)
            } else {
                list.add(0, GiscusReactionUi("👍", upvotes))
            }
        }
        list
    }
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        chips.forEach { reaction ->
            val key = REACTION_EMOJI_TO_KEY[reaction.emoji]
            val highlighted = reaction.count > 0
            Surface(
                shape = RoundedCornerShape(50),
                color = if (highlighted) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable(enabled = key != null) { if (key != null) onReact(key) },
            ) {
                Text(
                    "${reaction.emoji} ${reaction.count}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (highlighted) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                )
            }
        }
    }
}

/** 输入栏 Emoji 快捷面板使用的常用表情。 */
private val QUICK_EMOJIS = listOf("👍", "🎉", "😄", "❤️", "🚀", "👀", "🐱", "✨", "💡", "🙏", "🔥", "👏")

/** 底部原生评论输入栏：圆润 Material 3 卡片底栏 + 胶囊输入框 + 圆形发送按钮。 */
@Composable
private fun CommentComposer(
    replyTo: GiscusCommentUi?,
    sending: Boolean,
    loggedIn: Boolean,
    oauthConfigured: Boolean,
    onSend: (String, GiscusCommentUi?) -> Unit,
    onCancelReply: () -> Unit,
    onLogin: () -> Unit,
) {
    var text by remember { mutableStateOf("") }
    var emojiPanel by remember { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 2.dp,
        shadowElevation = 6.dp,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            replyTo?.let {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "回复 @${it.login}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = onCancelReply,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.height(28.dp),
                        ) { Text("取消", style = MaterialTheme.typography.labelMedium) }
                    }
                }
            }
            if (!loggedIn) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier.padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            if (oauthConfigured) {
                                "登录后即可发表评论与表态"
                            } else {
                                "未配置 Client ID：请先到「设置 → GitHub 留言板」填写自己的 OAuth App Client ID 后再登录（可点右侧按钮查看提示）"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            onClick = onLogin,
                            shape = RoundedCornerShape(50),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        ) { Text("GitHub 登录") }
                    }
                }
            } else {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TextField(
                        value = text,
                        onValueChange = { text = it },
                        modifier = Modifier.weight(1f),
                        placeholder = {
                            Text(
                                "写下你的留言…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                        maxLines = 4,
                        shape = RoundedCornerShape(24.dp),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                            disabledIndicatorColor = Color.Transparent,
                        ),
                        trailingIcon = {
                            IconButton(onClick = { emojiPanel = !emojiPanel }) {
                                SmileyIcon(expanded = emojiPanel)
                            }
                        },
                    )
                    FilledIconButton(
                        enabled = text.isNotBlank() && !sending,
                        onClick = {
                            onSend(text, replyTo)
                            text = ""
                            emojiPanel = false
                        },
                        shape = CircleShape,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        ),
                        modifier = Modifier.padding(bottom = 4.dp).size(44.dp),
                    ) {
                        if (sending) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        } else {
                            Icon(AppIcons.ArrowUp, contentDescription = "发送")
                        }
                    }
                }
                if (emojiPanel) {
                    EmojiQuickPanel(onPick = { emoji -> text += emoji })
                }
            }
        }
    }
}

/** 输入栏表情按钮：与 [AddReactionButton] 同风格的简洁单色笑脸（跟随主题色）。 */
@Composable
private fun SmileyIcon(expanded: Boolean, modifier: Modifier = Modifier) {
    val iconColor = if (expanded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(
        modifier
            .size(24.dp)
            .semantics { contentDescription = if (expanded) "收起表情面板" else "打开表情面板" },
    ) {
        val s = size.minDimension
        val stroke = s * 0.095f
        val cx = s * 0.5f
        val cy = s * 0.52f
        val r = s * 0.40f
        // 笑脸圆环
        drawCircle(
            color = iconColor,
            radius = r,
            center = Offset(cx, cy),
            style = Stroke(width = stroke),
        )
        // 左眼 / 右眼
        drawCircle(iconColor, radius = s * 0.055f, center = Offset(cx - r * 0.36f, cy - r * 0.20f))
        drawCircle(iconColor, radius = s * 0.055f, center = Offset(cx + r * 0.36f, cy - r * 0.20f))
        // 微笑弧线
        drawArc(
            color = iconColor,
            startAngle = 20f,
            sweepAngle = 140f,
            useCenter = false,
            topLeft = Offset(cx - r * 0.46f, cy - r * 0.14f),
            size = Size(r * 0.92f, r * 0.68f),
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
    }
}

/**
 * 「切换留言板」浮层：与设置页 GiscusConfigDialog 的文案 / 行为保持一致。
 * 槽位 1 内置默认只读展示；槽位 2 自定义槽位才可编辑并保存。槽位选择写回同一 DataStore（双向同步）。
 */
@Composable
private fun BoardSwitchDialog(
    origin: Rect,
    useCustom: Boolean,
    custom: GiscusConfig,
    onSwitch: (Boolean) -> Unit,
    onSave: (GiscusConfig) -> Unit,
    onDismiss: () -> Unit,
) {
    val builtIn = remember { GiscusConfig() }
    var slotCustom by remember { mutableStateOf(useCustom) }
    // 与设置页 GiscusConfigDialog 双向同步：外部切槽位时同步当前选中的槽位。
    LaunchedEffect(useCustom) { slotCustom = useCustom }
    val editing = if (slotCustom) custom else builtIn
    var repo by remember(slotCustom, editing.repo) { mutableStateOf(editing.repo) }
    var repoId by remember(slotCustom, editing.repoId) { mutableStateOf(editing.repoId) }
    var category by remember(slotCustom, editing.category) { mutableStateOf(editing.category) }
    var categoryId by remember(slotCustom, editing.categoryId) { mutableStateOf(editing.categoryId) }
    var mapping by remember(slotCustom, editing.mapping) { mutableStateOf(editing.mapping) }
    var term by remember(slotCustom, editing.term) { mutableStateOf(editing.term) }
    var lang by remember(slotCustom, editing.lang) { mutableStateOf(editing.lang) }

    ContainerTransformOverlay(origin = origin, onDismiss = onDismiss) { maxHeight, close ->
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("切换留言板", style = MaterialTheme.typography.titleLarge)
            Text(
                "选择要显示的讨论区，切换后会自动重新加载",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            BoardOptionRow(
                title = "槽位 1：内置默认（hpQc/discuss）",
                subtitle = "内置配置只读，可切到槽位 2 编辑自定义槽位",
                selected = !slotCustom,
                onClick = {
                    slotCustom = false
                    onSwitch(false)
                },
            )
            BoardOptionRow(
                title = "槽位 2：自定义槽位",
                subtitle = "使用你自己的 GitHub Discussions 仓库",
                selected = slotCustom,
                onClick = {
                    slotCustom = true
                    onSwitch(true)
                },
            )
            Text(
                if (slotCustom) {
                    "槽位 2：自定义槽位" + (if (useCustom) "（当前使用中）" else "") +
                        "。可直接编辑 repo / repoId / category / categoryId / mapping / term / lang 并保存。"
                } else {
                    "槽位 1：内置默认 hpQc/discuss" + (if (!useCustom) "（当前使用中）" else "") +
                        "。内置配置只读，可切到槽位 2 编辑自定义槽位。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider()
            Text(
                if (slotCustom) "槽位 2：自定义槽位配置" else "槽位 1：内置默认配置（只读）",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            OutlinedTextField(
                repo,
                { repo = it },
                label = { Text("repo（owner/name）") },
                singleLine = true,
                enabled = slotCustom,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                repoId,
                { repoId = it },
                label = { Text("repoId（R_…）") },
                singleLine = true,
                enabled = slotCustom,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                category,
                { category = it },
                label = { Text("category") },
                singleLine = true,
                enabled = slotCustom,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                categoryId,
                { categoryId = it },
                label = { Text("categoryId（DIC_…）") },
                singleLine = true,
                enabled = slotCustom,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "pathname 按页面路径匹配（App 内固定为 /）" +
                    "对不上就选 specific，把 term 填成 GitHub Discussions 标题喵",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("pathname", "specific", "url", "number").forEach { m ->
                    FilterChip(
                        selected = mapping == m,
                        onClick = { mapping = m },
                        enabled = slotCustom,
                        label = { Text(m) },
                    )
                }
            }
            OutlinedTextField(
                term,
                { term = it },
                label = { Text("term（specific 时填 discussion 标题）") },
                singleLine = true,
                enabled = slotCustom,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                lang,
                { lang = it },
                label = { Text("lang") },
                singleLine = true,
                enabled = slotCustom,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = close) { Text("取消") }
                Spacer(Modifier.width(8.dp))
                TextButton(
                    enabled = if (slotCustom) {
                        repo.isNotBlank() && repoId.isNotBlank() && categoryId.isNotBlank()
                    } else {
                        true
                    },
                    onClick = {
                        if (slotCustom) {
                            onSave(
                                custom.copy(
                                    repo = repo.trim(),
                                    repoId = repoId.trim(),
                                    category = category.trim(),
                                    categoryId = categoryId.trim(),
                                    mapping = mapping.trim().ifBlank { "pathname" },
                                    term = term.trim(),
                                    lang = lang.trim().ifBlank { "zh-CN" },
                                ),
                            )
                        } else {
                            // 槽位 1 为内置默认只读配置，保存时确保当前生效槽位为槽位 1。
                            onSwitch(false)
                        }
                        close()
                    },
                ) { Text(if (slotCustom) "保存槽位 2" else "保存") }
            }
        }
    }
}

@Composable
private fun BoardOptionRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = selected, onClick = onClick)
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (selected) {
                        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}

/** 常用 Emoji 快捷面板：点任意 Emoji 即插入当前输入文本。 */
@Composable
private fun EmojiQuickPanel(onPick: (String) -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            QUICK_EMOJIS.forEach { emoji ->
                Text(
                    emoji,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { onPick(emoji) }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                )
            }
        }
    }
}

/** 设备码登录 / 个人 Token 绑定弹窗。 */
@Composable
private fun DeviceLoginDialog(
    state: DeviceLoginState,
    onCopyAndOpen: () -> Unit,
    onBindToken: (String) -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    var token by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("登录 GitHub") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when (state) {
                    is DeviceLoginState.Requesting -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(10.dp))
                            Text("正在获取授权码…", style = MaterialTheme.typography.bodyMedium)
                        }
                    }

                    is DeviceLoginState.Awaiting -> {
                        if (state.needsClientId) {
                            Text(
                                "默认只读浏览使用 giscus 官方服务，无需自备 Client ID；" +
                                    "仅当需要在 App 内用设备码登录发表评论时，才需到「更多 → 设置 → GitHub 留言板」" +
                                    "填写自己的 GitHub OAuth App Client ID。也可以直接绑定下方个人 Token。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Text(
                                "在浏览器打开下面的网址，并输入这串授权码：",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    state.userCode,
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                )
                            }
                            Button(
                                onClick = onCopyAndOpen,
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(AppIcons.GitHub, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("复制授权码并打开 GitHub")
                            }
                            Text(
                                "已复制授权码，正在等待你完成授权…",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    is DeviceLoginState.Failed -> {
                        Text(
                            state.message ?: "登录失败，请重试",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                        TextButton(onClick = onRetry) { Text("重试") }
                    }

                    else -> Unit
                }
                HorizontalDivider()
                Text(
                    "或绑定个人 Token（PAT，classic 勾选 public_repo 即可）",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it },
                    label = { Text("ghp_… / github_pat_…") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(enabled = token.isNotBlank(), onClick = { onBindToken(token) }) {
                    Text("绑定 Token")
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
        dismissButton = {
            if (state is DeviceLoginState.Awaiting && !state.needsClientId) {
                TextButton(onClick = onCopyAndOpen) { Text("去 GitHub 网页查看") }
            }
        },
    )
}

/** 居中承载状态卡片的容器。 */
@Composable
private fun StateArea(content: @Composable () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

/** 通用的 M3 状态卡片：加载失败 / 未配置 / 空留言 共用。 */
@Composable
private fun StateCard(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    ElevatedCard(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(12.dp).size(26.dp),
                )
            }
            Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            subtitle?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            if (actionLabel != null && onAction != null) {
                Button(onClick = onAction, shape = RoundedCornerShape(50)) { Text(actionLabel) }
            }
        }
    }
}

/** 加载中：居中卡片，环形进度 + 文案「正在加载留言板…」。 */
@Composable
private fun LoadingState(modifier: Modifier = Modifier) {
    ElevatedCard(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            Text(
                "正在加载留言板…",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun openUrl(context: Context, url: String) {
    val safe = url.takeIf { it.isNotBlank() } ?: "https://github.com"
    runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(safe)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
