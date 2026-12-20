package com.infinite.progress.data

import com.infinite.progress.util.Http
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Giscus 公开讨论数据（方案 B：纯原生阅读，跳转浏览器发表评论）。
 *
 * 直接请求 `https://giscus.app/api/discussions`（giscus 官方客户端同款公开接口，无需鉴权），
 * 把返回的 GitHub Discussion / 评论 / 回复解析成纯原生 UI 模型。
 * 全程不涉及 WebView / AndroidView。
 */

// ---------------------------------------------------------------------------
// 原始接口响应（字段与 giscus.app 实际返回保持一致，多余字段由 AppJson.ignoreUnknownKeys 忽略）
// ---------------------------------------------------------------------------

@Serializable
private data class GiscusApiResponse(
    val discussion: GiscusDiscussionDto? = null,
)

@Serializable
private data class GiscusDiscussionDto(
    /** GraphQL Node ID：giscus API 若直接返回则复用它，评论时无需再查一次 Discussion。 */
    val id: String = "",
    val url: String = "",
    val totalCommentCount: Int = 0,
    val totalReplyCount: Int = 0,
    val reactionCount: Int = 0,
    /** Discussion 正文：giscus 评论接口通常不返回，但若返回则作为首条内容展示。 */
    val body: String = "",
    val bodyText: String = "",
    val bodyHTML: String = "",
    val title: String = "",
    val createdAt: String = "",
    val authorAssociation: String = "",
    val author: GiscusAuthorDto? = null,
    val comments: List<GiscusCommentDto> = emptyList(),
)

@Serializable
private data class GiscusCommentDto(
    val id: String = "",
    val url: String = "",
    val createdAt: String = "",
    val bodyHTML: String = "",
    val bodyText: String = "",
    val authorAssociation: String = "",
    val upvoteCount: Int = 0,
    val author: GiscusAuthorDto? = null,
    val reactions: Map<String, GiscusReactionDto> = emptyMap(),
    val replies: List<GiscusReplyDto> = emptyList(),
)

@Serializable
private data class GiscusReplyDto(
    val id: String = "",
    val url: String = "",
    val createdAt: String = "",
    val bodyHTML: String = "",
    val bodyText: String = "",
    val authorAssociation: String = "",
    val author: GiscusAuthorDto? = null,
    val reactions: Map<String, GiscusReactionDto> = emptyMap(),
)

@Serializable
private data class GiscusAuthorDto(
    val login: String = "",
    val avatarUrl: String = "",
    val url: String = "",
)

@Serializable
private data class GiscusReactionDto(
    val count: Int = 0,
    val viewerHasReacted: Boolean = false,
)

// ---------------------------------------------------------------------------
// 纯原生 UI 模型
// ---------------------------------------------------------------------------

data class GiscusReactionUi(val emoji: String, val count: Int)

data class GiscusCommentUi(
    val id: String,
    val login: String,
    val avatarUrl: String,
    val createdAt: String,
    val body: String,
    val upvotes: Int,
    val isOwner: Boolean,
    val url: String,
    val reactions: List<GiscusReactionUi>,
    val replies: List<GiscusCommentUi> = emptyList(),
)

sealed interface GiscusLoadResult {
    data class Success(
        val discussionUrl: String,
        val totalComments: Int,
        val comments: List<GiscusCommentUi>,
        val discussionId: String? = null,
    ) : GiscusLoadResult

    data class Empty(
        val discussionUrl: String,
        val discussionId: String? = null,
    ) : GiscusLoadResult
    data class NotFound(val fallbackUrl: String) : GiscusLoadResult
    data class Error(val message: String?) : GiscusLoadResult
}

// ---------------------------------------------------------------------------
// GitHub OAuth 设备码登录 / 账号 / GraphQL 写操作
// ---------------------------------------------------------------------------

/** GitHub 设备码登录下发的信息。 */
data class DeviceCodeInfo(
    val deviceCode: String,
    val userCode: String,
    val verificationUri: String,
    val interval: Int,
    val expiresIn: Int,
)

/** 轮询 access_token 的单次结果。 */
sealed interface DeviceTokenResult {
    data class Success(val token: String) : DeviceTokenResult
    data object Pending : DeviceTokenResult
    data object SlowDown : DeviceTokenResult
    data object Expired : DeviceTokenResult
    data class Denied(val message: String?) : DeviceTokenResult
    data class Error(val message: String?) : DeviceTokenResult
}

/** 登录后的 GitHub 账号信息。 */
data class GitHubAccount(val login: String, val name: String?, val avatarUrl: String)


// ---------------------------------------------------------------------------
// 仓库
// ---------------------------------------------------------------------------

class GiscusDiscussionRepository {

    /** 尚未创建 Discussion 或评论为空时的回退地址：仓库的 discussions 列表页。 */
    fun fallbackUrl(cfg: GiscusConfig): String {
        val repo = cfg.repo.trim().trimEnd('/')
        return if (repo.isBlank()) "https://github.com" else "https://github.com/$repo/discussions"
    }

    // ----- GitHub OAuth Device Flow -----

    /** 申请设备码：POST https://github.com/login/device/code（scope=public_repo read:user）。 */
    suspend fun requestDeviceCode(
        clientId: String,
        scope: String = "public_repo read:user",
    ): DeviceCodeInfo? = withContext(Dispatchers.IO) {
        val form = FormBody.Builder()
            .add("client_id", clientId)
            .add("scope", scope)
            .build()
        val request = Request.Builder()
            .url("https://github.com/login/device/code")
            .header("Accept", "application/json")
            .header("User-Agent", Http.USER_AGENT)
            .post(form)
            .build()
        runCatching {
            Http.client.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) return@use null
                val obj = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return@use null
                val deviceCode = obj["device_code"]?.jsonPrimitive?.contentOrNull ?: return@use null
                val userCode = obj["user_code"]?.jsonPrimitive?.contentOrNull ?: return@use null
                val uri = obj["verification_uri"]?.jsonPrimitive?.contentOrNull
                    ?: obj["verification_url"]?.jsonPrimitive?.contentOrNull
                    ?: "https://github.com/login/device"
                val interval = obj["interval"]?.jsonPrimitive?.intOrNull ?: 5
                val expiresIn = obj["expires_in"]?.jsonPrimitive?.intOrNull ?: 900
                DeviceCodeInfo(deviceCode, userCode, uri, interval, expiresIn)
            }
        }.getOrNull()
    }

    /** 轮询 access_token：POST https://github.com/login/oauth/access_token。 */
    suspend fun pollDeviceToken(
        clientId: String,
        deviceCode: String,
    ): DeviceTokenResult = withContext(Dispatchers.IO) {
        val form = FormBody.Builder()
            .add("client_id", clientId)
            .add("device_code", deviceCode)
            .add("grant_type", "urn:ietf:params:oauth:grant-type:device_code")
            .build()
        val request = Request.Builder()
            .url("https://github.com/login/oauth/access_token")
            .header("Accept", "application/json")
            .header("User-Agent", Http.USER_AGENT)
            .post(form)
            .build()
        runCatching {
            Http.client.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                val obj = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()
                val token = obj?.get("access_token")?.jsonPrimitive?.contentOrNull
                if (!token.isNullOrBlank()) return@use DeviceTokenResult.Success(token)
                when (obj?.get("error")?.jsonPrimitive?.contentOrNull) {
                    "authorization_pending" -> DeviceTokenResult.Pending
                    "slow_down" -> DeviceTokenResult.SlowDown
                    "expired_token" -> DeviceTokenResult.Expired
                    "access_denied" -> DeviceTokenResult.Denied(
                        obj?.get("error_description")?.jsonPrimitive?.contentOrNull,
                    )
                    else -> DeviceTokenResult.Error(
                        obj?.get("error_description")?.jsonPrimitive?.contentOrNull ?: "HTTP ${resp.code}",
                    )
                }
            }
        }.getOrElse { DeviceTokenResult.Error(it.localizedMessage) }
    }

    /** 用 access_token 拉取当前用户（头像 / 昵称）。 */
    suspend fun fetchUser(token: String): GitHubAccount? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("https://api.github.com/user")
            .header("Accept", "application/vnd.github+json")
            .header("Authorization", "Bearer $token")
            .header("User-Agent", Http.USER_AGENT)
            .build()
        runCatching {
            Http.client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string().orEmpty()
                val obj = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return@use null
                val login = obj["login"]?.jsonPrimitive?.contentOrNull ?: return@use null
                GitHubAccount(
                    login = login,
                    name = obj["name"]?.jsonPrimitive?.contentOrNull,
                    avatarUrl = obj["avatar_url"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                )
            }
        }.getOrNull()
    }

    // ----- GraphQL 写操作（评论 / 回复 / 点赞） -----

    /** 发表评论；[replyToId] 非空时作为回复挂在对应评论下。 */
    suspend fun addComment(
        token: String,
        discussionUrl: String,
        body: String,
        replyToId: String? = null,
        discussionId: String? = null,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            // 优先复用 Giscus API 已返回的 Discussion Node ID，减少一次 GraphQL 查询失败的风险。
            val targetDiscussionId = discussionId?.trim()?.takeIf { it.isNotEmpty() } ?: run {
                val (owner, name, number) = parseDiscussionUrl(discussionUrl)
                    ?: error("无法解析讨论地址：$discussionUrl")
                when (val resolved = resolveDiscussionId(token, owner, name, number)) {
                    is DiscussionIdResult.Found -> resolved.id
                    is DiscussionIdResult.NotFound -> error(resolved.message)
                    is DiscussionIdResult.Error -> error(resolved.message)
                }
            }
            val replyDecl = if (replyToId != null) ", \$replyToId: ID" else ""
            val replyUse = if (replyToId != null) ", replyToId: \$replyToId" else ""
            val mutation = """
                mutation(${'$'}discussionId: ID!, ${'$'}body: String!$replyDecl) {
                  addDiscussionComment(input: {discussionId: ${'$'}discussionId, body: ${'$'}body$replyUse}) {
                    comment { id }
                  }
                }
            """.trimIndent()
            val vars = mutableMapOf<String, Any?>("discussionId" to targetDiscussionId, "body" to body)
            if (replyToId != null) vars["replyToId"] = replyToId
            val result = graphqlOrThrow(token, mutation, vars)
            val errors = result["errors"]
            if (errors != null && errors !is JsonNull) error(formatGraphqlErrors(errors))
        }
    }

    /**
     * 新建一条 Discussion 并写入首条内容（[body] 即首条留言），返回新 Discussion 的 URL。
     * 用于留言板还没有对应 Discussion（giscus 返回 404）时直接留言。
     */
    suspend fun createDiscussion(
        token: String,
        repoId: String,
        categoryId: String,
        title: String,
        body: String,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val mutation = """
                mutation(${'$'}repoId: ID!, ${'$'}categoryId: ID!, ${'$'}title: String!, ${'$'}body: String!) {
                  createDiscussion(input: {repositoryId: ${'$'}repoId, categoryId: ${'$'}categoryId, title: ${'$'}title, body: ${'$'}body}) {
                    discussion { url }
                  }
                }
            """.trimIndent()
            val result = graphqlOrThrow(
                token,
                mutation,
                mapOf(
                    "repoId" to repoId,
                    "categoryId" to categoryId,
                    "title" to title,
                    "body" to body,
                ),
            )
            val errors = result["errors"]
            if (errors != null && errors !is JsonNull) error(formatGraphqlErrors(errors))
            result["data"]?.jsonObject
                ?.get("createDiscussion")?.jsonObject
                ?.get("discussion")?.jsonObject
                ?.get("url")?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.isNotBlank() }
                ?: error("未返回新讨论地址")
        }
    }

    /** 给某条评论点 👍。 */
    suspend fun addReaction(
        token: String,
        subjectId: String,
        content: String = "THUMBS_UP",
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val mutation = """
                mutation(${'$'}subjectId: ID!, ${'$'}content: ReactionContent!) {
                  addReaction(input: {subjectId: ${'$'}subjectId, content: ${'$'}content}) {
                    reaction { content }
                  }
                }
            """.trimIndent()
            val result = graphqlOrThrow(token, mutation, mapOf("subjectId" to subjectId, "content" to content))
            val errors = result["errors"]
            if (errors != null && errors !is JsonNull) error(formatGraphqlErrors(errors))
        }
    }

    /**
     * 把 GraphQL `errors` 数组里的完整信息（message / type / path / extensions）拼成可读文本，
     * 便于把权限拒绝（如 Announcements 分类不允许 createDiscussion）原因透出到 snackbar。
     */
    private fun formatGraphqlErrors(errors: kotlinx.serialization.json.JsonElement): String {
        val arr = errors as? JsonArray
        if (arr == null) return errors.toString()
        val parts = arr.mapNotNull { el ->
            val obj = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull el.toString()
            val segments = buildList {
                obj["message"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let { add(it) }
                obj["type"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let { add("type=$it") }
                obj["path"]?.let { add("path=$it") }
                obj["extensions"]?.takeIf { it !is JsonNull }?.let { add("extensions=$it") }
            }
            if (segments.isEmpty()) el.toString() else segments.joinToString(", ")
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString("；") ?: errors.toString()
    }

    private sealed interface DiscussionIdResult {
        data class Found(val id: String) : DiscussionIdResult
        data class NotFound(val message: String) : DiscussionIdResult
        data class Error(val message: String) : DiscussionIdResult
    }

    private fun resolveDiscussionId(token: String, owner: String, name: String, number: Int): DiscussionIdResult {
        val query = """
            query(${'$'}owner: String!, ${'$'}name: String!, ${'$'}number: Int!) {
              repository(owner: ${'$'}owner, name: ${'$'}name) {
                discussion(number: ${'$'}number) { id }
              }
            }
        """.trimIndent()
        val result = when (val call = graphql(
            token,
            query,
            mapOf("owner" to owner, "name" to name, "number" to number),
        )) {
            is GraphqlCallResult.Failure -> return DiscussionIdResult.Error(
                "解析 Discussion ID 失败：${call.message}",
            )
            is GraphqlCallResult.Success -> call.json
        }
        val errors = result["errors"]
        if (errors != null && errors !is JsonNull) {
            return DiscussionIdResult.Error(
                "解析 Discussion ID 失败：${formatGraphqlErrors(errors)}",
            )
        }
        val data = result["data"] as? JsonObject
            ?: return DiscussionIdResult.Error("解析 Discussion ID 失败：GraphQL 响应缺少 data")
        val repository = data["repository"] as? JsonObject
            ?: return DiscussionIdResult.NotFound("未找到仓库 $owner/$name，或无权访问该仓库")
        val discussionEl = repository["discussion"]
        if (discussionEl == null || discussionEl is JsonNull) {
            return DiscussionIdResult.NotFound("未找到对应 Discussion #$number（$owner/$name）")
        }
        val id = runCatching { discussionEl.jsonObject["id"]?.jsonPrimitive?.contentOrNull }.getOrNull()
        if (id.isNullOrBlank()) {
            return DiscussionIdResult.NotFound("Discussion #$number 未返回可用 ID（$owner/$name）")
        }
        return DiscussionIdResult.Found(id)
    }

    private fun parseDiscussionUrl(url: String): Triple<String, String, Int>? {
        val m = Regex("github\\.com/([^/]+)/([^/]+)/discussions/(\\d+)").find(url) ?: return null
        val owner = m.groupValues[1]
        val name = m.groupValues[2]
        val number = m.groupValues[3].toIntOrNull() ?: return null
        return Triple(owner, name, number)
    }

    private sealed interface GraphqlCallResult {
        data class Success(val json: JsonObject) : GraphqlCallResult
        data class Failure(val message: String) : GraphqlCallResult
    }

    /**
     * 执行 GraphQL 请求并把失败原因完整保留下来：
     * HTTP 状态码（附响应体 / GraphQL errors）、网络异常、非 JSON 响应都不再静默吞掉。
     */
    private fun graphql(token: String, query: String, variables: Map<String, Any?>): GraphqlCallResult {
        val payload = buildJsonObject {
            put("query", JsonPrimitive(query))
            put(
                "variables",
                buildJsonObject {
                    variables.forEach { (key, value) ->
                        val element = when (value) {
                            null -> JsonNull
                            is Int -> JsonPrimitive(value)
                            is Boolean -> JsonPrimitive(value)
                            else -> JsonPrimitive(value.toString())
                        }
                        put(key, element)
                    }
                },
            )
        }
        val request = Request.Builder()
            .url("https://api.github.com/graphql")
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")
            .header("User-Agent", Http.USER_AGENT)
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()
        return try {
            Http.client.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@use GraphqlCallResult.Failure(describeHttpFailure(resp.code, body))
                }
                val json = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()
                if (json == null) {
                    GraphqlCallResult.Failure(
                        "HTTP ${resp.code} 返回了无法解析的 JSON：${body.trim().take(240)}",
                    )
                } else {
                    GraphqlCallResult.Success(json)
                }
            }
        } catch (e: Exception) {
            GraphqlCallResult.Failure(
                "网络异常：${e.localizedMessage ?: e.javaClass.simpleName}（${e.javaClass.simpleName}）",
            )
        }
    }

    private fun graphqlOrThrow(token: String, query: String, variables: Map<String, Any?>): JsonObject =
        when (val call = graphql(token, query, variables)) {
            is GraphqlCallResult.Success -> call.json
            is GraphqlCallResult.Failure -> error(call.message)
        }

    private fun describeHttpFailure(code: Int, body: String): String {
        val json = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()
        val detail = when {
            json == null -> body.trim().takeIf { it.isNotEmpty() }?.take(240)
            else -> {
                val errors = json["errors"]
                when {
                    errors != null && errors !is JsonNull -> formatGraphqlErrors(errors)
                    else -> json["message"]?.jsonPrimitive?.contentOrNull
                        ?: json.toString().take(240)
                }
            }
        }
        return if (detail.isNullOrBlank()) "HTTP $code" else "HTTP $code：$detail"
    }


    /**
     * 拉取并解析某条 Discussion 的评论。
     *
     * term 选择：显式配置了 term 就用它；否则（mapping == pathname 且 term 为空）依次尝试
     * "index" 与 "/"（giscus 根路径在不同仓库里可能落到其一），任一命中即可，全 404 视为未创建。
     */
    suspend fun load(cfg: GiscusConfig): GiscusLoadResult = withContext(Dispatchers.IO) {
        val fallback = fallbackUrl(cfg)
        val terms = termCandidates(cfg)
        var sawNotFound = false
        var lastError: String? = null

        for (term in terms) {
            when (val r = fetchOnce(cfg, term)) {
                is Fetch.Found -> return@withContext toResult(r.discussion, fallback)
                is Fetch.NotFound -> {
                    sawNotFound = true
                    lastError = r.message
                }
                is Fetch.Error -> return@withContext GiscusLoadResult.Error(r.message)
            }
        }
        if (sawNotFound) GiscusLoadResult.NotFound(fallback)
        else GiscusLoadResult.Error(lastError)
    }

    private fun termCandidates(cfg: GiscusConfig): List<String> {
        val explicit = cfg.term.trim()
        if (explicit.isNotEmpty()) return listOf(explicit)
        // 默认 repo 的根 discussion 落在 "index"；"/" 作为兜底。
        return listOf("index", "/")
    }

    private sealed interface Fetch {
        data class Found(val discussion: GiscusDiscussionDto) : Fetch
        data class NotFound(val message: String?) : Fetch
        data class Error(val message: String?) : Fetch
    }

    private fun fetchOnce(cfg: GiscusConfig, term: String): Fetch {
        val url = buildUrl(cfg, term) ?: return Fetch.Error("无效的仓库配置")
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", Http.USER_AGENT)
            .build()
        return try {
            Http.client.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                when {
                    resp.code == 404 -> Fetch.NotFound(extractError(body))
                    !resp.isSuccessful -> Fetch.Error(extractError(body) ?: "HTTP ${resp.code}")
                    else -> {
                        val discussion = runCatching {
                            AppJson.decodeFromString(GiscusApiResponse.serializer(), body)
                        }.getOrNull()?.discussion
                        if (discussion != null) Fetch.Found(discussion)
                        else Fetch.NotFound(extractError(body))
                    }
                }
            }
        } catch (e: Exception) {
            Fetch.Error(e.localizedMessage)
        }
    }

    private fun buildUrl(cfg: GiscusConfig, term: String): String? {
        val base = "https://giscus.app/api/discussions".toHttpUrlOrNull() ?: return null
        return base.newBuilder()
            .addQueryParameter("repo", cfg.repo.trim())
            .addQueryParameter("category", cfg.category.trim())
            .addQueryParameter("term", term)
            .addQueryParameter("strict", "false")
            .addQueryParameter("first", "20")
            .addQueryParameter("mapping", cfg.mapping.trim().ifBlank { "pathname" })
            .build()
            .toString()
    }

    private fun extractError(body: String): String? =
        runCatching {
            val re = Regex("\"error\"\\s*:\\s*\"([^\"]*)\"")
            re.find(body)?.groupValues?.getOrNull(1)
        }.getOrNull()
            ?: body.takeIf { it.isNotBlank() }?.take(140)

    private fun toResult(dto: GiscusDiscussionDto, fallback: String): GiscusLoadResult {
        val url = dto.url.takeIf { it.isNotBlank() } ?: fallback
        val discussionId = dto.id.takeIf { it.isNotBlank() }
        val mappedComments = dto.comments.map { mapComment(it) }
        // Discussion 正文本身（若接口返回）视作最前面的一条内容，避免「只有正文、没有评论」时显示“还没有留言”。
        val bodyText = htmlToPlain(
            dto.bodyHTML.ifBlank { dto.bodyText.ifBlank { dto.body } },
        )
        val bodyComment = bodyText.takeIf { it.isNotBlank() }?.let { text ->
            GiscusCommentUi(
                id = "discussion-body-${dto.url.ifBlank { dto.title.ifBlank { "body" } }}",
                login = dto.author?.login?.takeIf { it.isNotBlank() } ?: "ghost",
                avatarUrl = dto.author?.avatarUrl.orEmpty(),
                createdAt = formatTime(dto.createdAt),
                body = text,
                upvotes = 0,
                isOwner = isOwner(dto.authorAssociation),
                url = url,
                reactions = emptyList(),
                replies = emptyList(),
            )
        }
        val comments = listOfNotNull(bodyComment) + mappedComments
        return if (comments.isEmpty()) {
            GiscusLoadResult.Empty(url, discussionId)
        } else {
            GiscusLoadResult.Success(
                discussionUrl = url,
                totalComments = maxOf(dto.totalCommentCount, comments.size),
                comments = comments,
                discussionId = discussionId,
            )
        }
    }

    private fun mapComment(dto: GiscusCommentDto): GiscusCommentUi = GiscusCommentUi(
        id = dto.id.ifBlank { dto.url },
        login = dto.author?.login?.takeIf { it.isNotBlank() } ?: "ghost",
        avatarUrl = dto.author?.avatarUrl.orEmpty(),
        createdAt = formatTime(dto.createdAt),
        body = htmlToPlain(dto.bodyHTML.ifBlank { dto.bodyText }),
        upvotes = dto.upvoteCount,
        isOwner = isOwner(dto.authorAssociation),
        url = dto.url,
        reactions = mapReactions(dto.reactions),
        replies = dto.replies.map { mapReply(it) },
    )

    private fun mapReply(dto: GiscusReplyDto): GiscusCommentUi = GiscusCommentUi(
        id = dto.id.ifBlank { dto.url },
        login = dto.author?.login?.takeIf { it.isNotBlank() } ?: "ghost",
        avatarUrl = dto.author?.avatarUrl.orEmpty(),
        createdAt = formatTime(dto.createdAt),
        body = htmlToPlain(dto.bodyHTML.ifBlank { dto.bodyText }),
        upvotes = 0,
        isOwner = isOwner(dto.authorAssociation),
        url = dto.url,
        reactions = mapReactions(dto.reactions),
        replies = emptyList(),
    )

    private fun isOwner(association: String): Boolean =
        association.equals("OWNER", true) || association.equals("MEMBER", true) ||
            association.equals("COLLABORATOR", true)

    private fun mapReactions(map: Map<String, GiscusReactionDto>): List<GiscusReactionUi> =
        REACTION_ORDER.mapNotNull { (key, emoji) ->
            val count = map[key]?.count ?: 0
            if (count > 0) GiscusReactionUi(emoji, count) else null
        }

    // ----- 文本处理 -----

    private fun formatTime(iso: String): String = runCatching {
        Instant.parse(iso).atZone(ZoneId.systemDefault()).format(TIME_FORMAT)
    }.getOrDefault(iso)

    /** 把 GitHub 下发的 bodyHTML 转成干净纯文本（保留段落/换行，去掉所有标签与实体）。 */
    private fun htmlToPlain(html: String): String {
        if (html.isBlank()) return ""
        var s = html
        s = s.replace(Regex("(?i)<br\\s*/?>"), "\n")
        s = s.replace(Regex("(?i)</p\\s*>"), "\n\n")
        s = s.replace(Regex("(?i)<p[^>]*>"), "")
        s = s.replace(Regex("(?i)<li[^>]*>"), "• ")
        s = s.replace(Regex("(?i)</li\\s*>"), "\n")
        s = s.replace(Regex("(?i)</div\\s*>"), "\n")
        s = s.replace(Regex("<[^>]+>"), "")
        s = decodeEntities(s)
        s = s.replace("\r\n", "\n").replace('\r', '\n')
        s = s.replace(Regex("[ \t]+\n"), "\n")
        s = s.replace(Regex("\n{3,}"), "\n\n")
        return s.trim()
    }

    private fun decodeEntities(input: String): String {
        var s = input
            .replace("&nbsp;", " ")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&#x27;", "'")
            .replace("&apos;", "'")
            .replace("&mdash;", "—")
            .replace("&ndash;", "–")
            .replace("&hellip;", "…")
            .replace("&amp;", "&")
        s = Regex("&#x([0-9a-fA-F]+);").replace(s) { m ->
            val cp = m.groupValues[1].toIntOrNull(16)
            if (cp != null && Character.isValidCodePoint(cp)) String(Character.toChars(cp)) else ""
        }
        s = Regex("&#(\\d+);").replace(s) { m ->
            val cp = m.groupValues[1].toIntOrNull()
            if (cp != null && Character.isValidCodePoint(cp)) String(Character.toChars(cp)) else ""
        }
        return s
    }

    private companion object {
        val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

        val REACTION_ORDER: List<Pair<String, String>> = listOf(
            "THUMBS_UP" to "👍",
            "THUMBS_DOWN" to "👎",
            "LAUGH" to "😄",
            "HOORAY" to "🎉",
            "CONFUSED" to "😕",
            "HEART" to "❤️",
            "ROCKET" to "🚀",
            "EYES" to "👀",
        )
    }
}
