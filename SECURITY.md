# 安全与上传须知（禁止上传敏感信息）

> 这份文件是**硬约束**：仓库（GitHub 上的 `Meow-Pace`）里**绝不能**出现下面列出的任何
> 密钥、令牌、签名材料或私有 API。开源仓库一旦泄露这些内容，等于把发布签名和账号权限
> 一起送人。任何人（包括 AI 助手）在提交前都必须对照本清单自检。

## 一、绝对禁止提交的文件（已在 `.gitignore` 拦截，禁止用 `git add -f` 强行加入）

| 文件 / 目录 | 里面是什么 | 泄露后果 |
|---|---|---|
| `keystore.properties` | 发布签名用的 storePassword / keyPassword / alias / storeFile 路径 | 别人可签出和你一模一样的 APK，冒充你发布 |
| `keystore/`（`*.jks` / `*.keystore`） | 发布签名证书本体 | 同上，且无法追回，只能换签名（用户需卸载重装） |
| `local.properties` | 本机 Android SDK 路径等本机信息 | 泄露本机目录结构（低危，但没必要公开） |
| `*.pem` / `*.p12` / `*.key` / `*.jks` / `*.keystore` | 任意私钥 / 证书 | 视用途而定，一律视为高危 |
| `.env` / `.env.*` / `secrets/` / `secrets.*` | 环境变量、API key、账号口令 | 账号被盗、API 被滥用 |
| `google-services.json` / 任何 `*firebase*` 配置 | 云端服务密钥 | 云端资源被滥用 |
| 抓包/调试得到的 Cookie、GitHub Token、OAuth Token | 账号登录态 | 账号被接管 |

## 二、绝对禁止写进源码或文档的内容

- ❌ GitHub Personal Access Token（`ghp_...` / `github_pat_...`）、OAuth Token、登录 Cookie
- ❌ 任何服务器/API 的 `api_key`、`secret`、`access_token`、`client_secret`
- ❌ 发布签名的口令、证书口令
- ❌ 个人隐私（真实姓名+住址、可定位的私人信息）

> 本仓库源码已核对：**不含任何硬编码密钥**。App 运行时产生的登录态 Cookie / 设置只存在
> 设备本地的 DataStore 里，不会写入代码仓库；导出数据包（含 Cookie）也不应上传到仓库。

## 三、提交前自检（每次 push 前跑一遍）

```powershell
# 1) 看将要提交的文件里有没有敏感项
git status
git ls-files | Select-String -Pattern 'keystore|\.jks|\.keystore|\.pem|\.p12|\.key|\.env|secret|token|local\.properties'
# 2) 抽查改动里有没有疑似密钥字符串
git diff --cached | Select-String -Pattern 'ghp_|github_pat_|api[_-]?key|secret|password|BEGIN .*PRIVATE'
```

上面两条**应当没有任何输出**（除 `build.gradle.kts` 里读取 `keystoreProps` 的正常代码外）。
一旦有输出 → 立刻 `git reset` 该文件，不要 push。

## 四、万一误提交了怎么办

1. **先撤销/重置对应的 Token、API key、签名**（在对应平台后台作废），这一步最优先。
2. 清理历史：`git filter-repo --path <敏感文件> --invert-paths`（或 BFG Repo-Cleaner）。
3. 强推清理后的历史，并通知所有协作者重新克隆。
4. 换发布签名并发布新版本（旧签名视为已泄露）。

## 五、发布与更新（GitHub Releases）

- 每次发版：`versionName` / `versionCode` 递增 → 构建 `app-release.apk` → 在 GitHub
  **Releases** 新建一个 tag（如 `v0.4.6`），把 APK 作为附件上传。
- App 内「设置 → 关于 → 检查更新」通过 `https://api.github.com/repos/<owner>/Meow-Pace/releases/latest`
  读取最新版本号与 APK 下载地址，比对后提示用户**手动下载安装**（不静默更新）。
- 仓库请保持 **Public**：未登录的 Releases 查询才能工作；私有仓库需要额外 Token，不建议把
  Token 打进 App。
