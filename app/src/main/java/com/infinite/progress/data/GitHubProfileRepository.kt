package com.infinite.progress.data

import android.webkit.CookieManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * 留言板里登录过的 GitHub 身份。
 * GitHub 有两个名字：登录名（@hpQc）和用户自定义的显示名（如 QWQ），
 * 首页优先显示显示名，没有才退回登录名。
 */
data class GitHubProfile(
    val login: String,
    val name: String,
    val avatarUrl: String,
) {
    val displayName: String get() = name.ifBlank { login }
}

/**
 * 从 WebView 的 GitHub 登录 Cookie 推断当前用户；拿不到就让用户填一次登录名。
 * 头像与显示名走公开 API（api.github.com/users/{login}）。
 */
class GitHubProfileRepository(private val settingsRepository: SettingsRepository) {

    val profile: Flow<GitHubProfile?> = settingsRepository.settings.map { s ->
        s.githubLogin?.let { login ->
            GitHubProfile(login, s.githubName.orEmpty(), s.githubAvatar.orEmpty())
        }
    }

    @Volatile
    private var refreshedThisProcess = false

    /** 每个进程只真正请求一次：首页每次重建 ViewModel 不该重复打网络。 */
    suspend fun refreshOnce(): GitHubProfile? {
        if (refreshedThisProcess) return null
        refreshedThisProcess = true
        return refresh()
    }

    suspend fun refresh(): GitHubProfile? = withContext(Dispatchers.IO) {
        // 优先用 WebView 里的实时 Cookie；覆盖安装后 WebView 为空则用存档恢复出来的那份
        val cookie = runCatching {
            CookieManager.getInstance().getCookie("https://github.com")
        }.getOrNull()?.takeIf { it.contains("user_session") }
            ?: settingsRepository.cachedGitHubCookie?.takeIf { it.contains("user_session") }
        if (cookie.isNullOrBlank()) return@withContext null

        val html = runCatching { httpGet("https://github.com/", cookie) }.getOrNull()
            ?: return@withContext null
        val login = Regex("<meta name=\"user-login\" content=\"([^\"]+)\"")
            .find(html)?.groupValues?.getOrNull(1)
            ?.takeIf { it.isNotBlank() }
            ?: return@withContext null

        val info = resolve(login)
        settingsRepository.saveGitHubProfile(login, info.name, info.avatar)
        GitHubProfile(login, info.name, info.avatar)
    }

    /** 已关联但显示名/头像缺失（或旧格式）时补一次。 */
    suspend fun ensureProfile() = withContext(Dispatchers.IO) {
        val s = settingsRepository.snapshot()
        val login = s.githubLogin ?: return@withContext
        val hasAvatar = s.githubAvatar.orEmpty().contains("avatars.githubusercontent.com")
        if (hasAvatar && !s.githubName.isNullOrBlank()) return@withContext
        val info = resolve(login)
        settingsRepository.saveGitHubProfile(
            login,
            info.name.ifBlank { s.githubName.orEmpty() },
            info.avatar.ifBlank { s.githubAvatar.orEmpty() },
        )
    }

    /** 手动关联：giscus 的登录态存在 localStorage 里，拿不到用户名，所以允许填一次。 */
    suspend fun setLogin(login: String) = withContext(Dispatchers.IO) {
        val clean = login.trim().removePrefix("@")
        if (clean.isBlank()) return@withContext
        settingsRepository.saveGitHubProfile(clean, null, "")
        val info = resolve(clean)
        settingsRepository.saveGitHubProfile(clean, info.name, info.avatar)
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        settingsRepository.clearGitHubProfile()
    }

    private data class Info(val name: String, val avatar: String)

    /**
     * github.com/{login}.png 这个老捷径已不可用，真实头像在 avatars.githubusercontent.com/u/{id}，
     * 顺带能拿到用户自定义的显示名（"name" 字段）。
     */
    private fun resolve(login: String): Info {
        val json = runCatching { httpGet("https://api.github.com/users/$login") }.getOrNull()
            ?: return Info("", "")
        val name = Regex("\"name\"\\s*:\\s*\"([^\"]*)\"")
            .find(json)?.groupValues?.getOrNull(1).orEmpty()
        val avatar = Regex("\"avatar_url\"\\s*:\\s*\"([^\"]+)\"")
            .find(json)?.groupValues?.getOrNull(1).orEmpty()
        return Info(name, avatar)
    }

    private fun httpGet(url: String, cookie: String? = null): String {
        val req = okhttp3.Request.Builder()
            .url(url)
            .header("User-Agent", com.infinite.progress.util.Http.USER_AGENT)
            .header("Accept", "application/vnd.github+json")
            .apply { if (!cookie.isNullOrBlank()) header("Cookie", cookie) }
            .build()
        return com.infinite.progress.util.Http.client.newCall(req).execute().use { resp ->
            resp.body?.string().orEmpty()
        }
    }
}
