package com.lensen.one.data

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.append
import io.ktor.client.request.forms.formData
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.util.reflect.TypeInfo
import io.ktor.util.reflect.typeInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromJsonElement
import kotlin.time.Clock

/**
 * API 客户端：
 * - 自动带 Bearer Token
 * - 401 时按请求发起时快照的 accountKey 续签并重放一次，避免多账号切换期间误清/误写其他账号的令牌
 * - 续签与多账号后台保活共用同一把全进程 [refreshMutex]，杜绝并发刷新触发服务端令牌被盗全吊销
 * - 业务错误（code != 0）统一抛 ApiException
 */
class ApiClient(
    val tokenStore: TokenStore,
    /** true = 不管在不在阴阳（假）界面都发给真服务器。长连接服务用它：续签令牌、补看未读要的是真的 */
    private val realOnly: Boolean = false,
) {

    /** 这个接口是转给假数据（见 DecoyBackend）还是发给真服务器（inline 函数里要用，所以对外可见） */
    @PublishedApi
    internal val useDecoy: Boolean get() = DecoyBackend.active && !realOnly

    var baseUrl: String = tokenStore.read()?.baseUrl ?: DEFAULT_BASE_URL

    @PublishedApi
    internal val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    private val client = HttpClient {
        install(ContentNegotiation) { json(json) }
        install(HttpTimeout) {
            connectTimeoutMillis = 15_000
            socketTimeoutMillis = 30_000
        }
        expectSuccess = false
    }

    fun close() {
        runCatching { client.close() }
    }

    suspend inline fun <reified T> get(path: String): ApiEnvelope<T> =
        if (useDecoy) decoy<T>(HttpMethod.Get, path, null)
        else runWithRefresh<T>(HttpMethod.Get, path, null, typeInfo<ApiEnvelope<T>>())

    suspend inline fun <reified T, reified B> post(path: String, body: B): ApiEnvelope<T> =
        if (useDecoy) decoy<T>(HttpMethod.Post, path, json.encodeToString(body))
        else runWithRefresh<T>(HttpMethod.Post, path, json.encodeToString(body), typeInfo<ApiEnvelope<T>>())

    suspend inline fun <reified T> delete(path: String): ApiEnvelope<T> =
        if (useDecoy) decoy<T>(HttpMethod.Delete, path, null)
        else runWithRefresh<T>(HttpMethod.Delete, path, null, typeInfo<ApiEnvelope<T>>())

    suspend inline fun <reified T, reified B> put(path: String, body: B): ApiEnvelope<T> =
        if (useDecoy) decoy<T>(HttpMethod.Put, path, json.encodeToString(body))
        else runWithRefresh<T>(HttpMethod.Put, path, json.encodeToString(body), typeInfo<ApiEnvelope<T>>())

    /** 阴阳界面（见 DecoyBackend）：接口一个都不发给服务器，由它回答。出错和真服务器一样抛 ApiException */
    @PublishedApi
    internal suspend inline fun <reified T> decoy(method: HttpMethod, path: String, body: String?): ApiEnvelope<T> {
        val envelope = json.decodeFromJsonElement<ApiEnvelope<T>>(DecoyBackend.request(method, path, body))
        if (envelope.code != 0) throw ApiException(envelope.code, envelope.message)
        return envelope
    }

    /** 请求 + 401 续签重试（inline 函数不能递归，故放在这里） */
    @PublishedApi
    internal suspend fun <T> runWithRefresh(
        httpMethod: HttpMethod,
        path: String,
        bodyText: String?,
        responseType: TypeInfo,
    ): ApiEnvelope<T> {
        val response = authorized("$httpMethod $path") { token, url -> execute(httpMethod, url, path, bodyText, token) }
        val envelope = try {
            response.body<ApiEnvelope<T>>(typeInfo = responseType)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.d("net", "parse-fail [$path] ${e::class.simpleName}")
            throw ApiException(50000, "服务返回了无法解析的内容")
        }
        if (envelope.code != 0) throw ApiException(envelope.code, envelope.message)
        return envelope
    }

    fun resolveUrl(path: String): String {
        val session = tokenStore.read()
        val targetUrl = (session?.baseUrl ?: baseUrl).trimEnd('/')
        checkTransportSecurity(targetUrl)
        return targetUrl + path
    }

    /** 下载二进制（账目截图、聊天媒体），同样支持 401 续签重试 */
    suspend fun fetchBytes(path: String): ByteArray {
        if (useDecoy) return DecoyBackend.bytes(path)
        val response = authorized("GET $path") { token, url ->
            with(client) {
                get(url + path) {
                    token?.let { header("Authorization", "Bearer $it") }
                }
            }
        }
        if (response.status.value != 200) throw ApiException(response.status.value, "下载失败")
        return response.body()
    }

    suspend fun uploadImage(bytes: ByteArray, fileName: String, mime: String): UploadView {
        if (useDecoy) return UploadView("decoy/$fileName", mime).also { DecoyBackend.keepUpload(it.path, bytes) }
        val response = authorized("POST /api/uploads") { token, url ->
            with(client) {
                post(url + "/api/uploads") {
                    token?.let { header("Authorization", "Bearer $it") }
                    setBody(
                        MultiPartFormDataContent(
                            formData {
                                append(
                                    "file",
                                    bytes,
                                    Headers.build {
                                        append(HttpHeaders.ContentType, mime)
                                        append(HttpHeaders.ContentDisposition, "filename=\"$fileName\"")
                                    },
                                )
                            },
                        )
                    )
                }
            }
        }
        val envelope = try {
            response.body<ApiEnvelope<UploadView>>()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.d("net", "upload-parse-fail ${e::class.simpleName}")
            throw ApiException(50000, "上传返回无法解析的内容")
        }
        if (envelope.code != 0) throw ApiException(envelope.code, envelope.message)
        return envelope.data ?: throw ApiException(50000, "上传结果为空")
    }

    /** 尽力通知服务端吊销 refreshToken（失败不影响本地退出） */
    suspend fun logoutSession(session: StoredSession) {
        if (useDecoy) return
        val url = session.baseUrl.trimEnd('/')
        if (REQUIRE_HTTPS && !url.startsWith("https://")) return
        runCatching {
            with(client) {
                post(url + "/api/auth/logout") {
                    header("Authorization", "Bearer ${session.accessToken}")
                    contentType(ContentType.Application.Json)
                    setBody(json.encodeToString(RefreshBody.serializer(), RefreshBody(session.refreshToken)))
                }
            }
        }
    }

    // ---------- 会话 ----------

    private enum class RefreshResult { OK, EXPIRED, UNAVAILABLE, SWITCHED }

    private fun checkTransportSecurity(url: String) {
        if (REQUIRE_HTTPS && !url.startsWith("https://")) {
            throw ApiException(40000, "安全连接仅支持 HTTPS")
        }
    }

    /**
     * 带会话执行一次请求；返回 401 时按发起时快照的 accountKey 续签一次并重试。
     * 请求进行中页面被切走或账号被切换属于正常情况，取消本次请求且绝不误伤新账号。
     */
    private suspend fun authorized(
        tag: String,
        request: suspend (accessToken: String?, url: String) -> HttpResponse,
    ): HttpResponse {
        val isPublicLogin = tag == "POST /api/auth/login" || tag == "POST /api/auth/register"
        var retried = false
        while (true) {
            val (accountKey, session) = if (isPublicLogin) {
                null to null
            } else {
                withAccountLock { tokenStore.currentAccountKey() to tokenStore.read() }
            }
            val targetUrl = (session?.baseUrl ?: baseUrl).trimEnd('/')
            checkTransportSecurity(targetUrl)
            val used = session?.accessToken
            val response = try {
                request(used, targetUrl)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.d("net", "request-fail [$tag] ${e::class.simpleName}")
                throw e
            }
            if (response.status.value != 401 || retried) return response
            if (accountKey == null) throw SessionExpiredException()
            when (mutexFor(accountKey).withLock { refreshSession(accountKey, used) }) {
                RefreshResult.OK -> retried = true
                RefreshResult.SWITCHED -> throw CancellationException("account switched")
                RefreshResult.EXPIRED -> throw SessionExpiredException()
                // 网络/服务端暂时不可用：会话保留，本次请求按失败处理
                RefreshResult.UNAVAILABLE -> throw ApiException(50301, "网络异常，请检查网络")
            }
        }
    }

    /**
     * 用 refreshToken 换新令牌，必须在 [refreshMutex] 内调用。
     * - 等锁期间已被别的请求续过：直接用新令牌重试
     * - 续期不可被调用方取消：服务端一旦轮换旧令牌，新令牌必须落盘
     * - 仅操作发起请求时的 [accountKey]，不会误清或误写用户切到的另一个账号
     */
    private suspend fun refreshSession(accountKey: String, staleAccessToken: String?): RefreshResult {
        val account = tokenStore.account(accountKey)
            ?: return if (tokenStore.currentAccountKey() == null) RefreshResult.EXPIRED else RefreshResult.SWITCHED
        if (account.accessToken != staleAccessToken) {
            return if (tokenStore.currentAccountKey() == accountKey) RefreshResult.OK else RefreshResult.SWITCHED
        }
        val targetUrl = account.baseUrl.trimEnd('/')
        checkTransportSecurity(targetUrl)
        return withContext(NonCancellable) {
            val response = requestRefresh(targetUrl, account.refreshToken) ?: return@withContext RefreshResult.UNAVAILABLE
            when {
                response.status.value == 200 -> {
                    val tokens = runCatching { response.body<ApiEnvelope<TokenResponse>>().data }.getOrNull()
                    if (tokens == null) {
                        AppLog.d("net", "refresh-fail: missing data")
                        RefreshResult.UNAVAILABLE
                    } else {
                        tokenStore.updateTokensIfMatches(
                            accountKey,
                            account.refreshToken,
                            StoredSession(tokens.accessToken, tokens.refreshToken, targetUrl),
                        )
                        if (tokenStore.currentAccountKey() == accountKey) RefreshResult.OK else RefreshResult.SWITCHED
                    }
                }
                response.status.value == 401 || response.status.value == 403 -> {
                    AppLog.d("net", "refresh-rejected: http ${response.status.value}")
                    val wasCurrent = tokenStore.currentAccountKey() == accountKey
                    tokenStore.clearAccount(accountKey)
                    if (wasCurrent) RefreshResult.EXPIRED else RefreshResult.SWITCHED
                }
                else -> {
                    AppLog.d("net", "refresh-fail: http ${response.status.value}")
                    RefreshResult.UNAVAILABLE
                }
            }
        }
    }

    /** 拿一个续签令牌去问服务端换新的。网络不通返回 null（取消原样抛出，不算失败） */
    private suspend fun requestRefresh(url: String, refreshToken: String): HttpResponse? = try {
        val cleanUrl = url.trimEnd('/')
        checkTransportSecurity(cleanUrl)
        with(client) {
            post(cleanUrl + "/api/auth/refresh") {
                contentType(ContentType.Application.Json)
                setBody(json.encodeToString(RefreshBody.serializer(), RefreshBody(refreshToken)))
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppLog.d("net", "refresh-fail ${e::class.simpleName}")
        null
    }

    /**
     * 替其他已登录账号续签令牌（多账号保活）：按 accountKey 分粒度加锁，
     * 避免某个沉睡账号服务器超时阻塞当前活跃账号的 401 续签与 SSE 重连。
     */
    suspend fun keepOtherAccountsAlive() {
        val currentKey = tokenStore.currentAccountKey()
        val now = Clock.System.now().toEpochMilliseconds()
        for (seen in tokenStore.accounts()) {
            if (seen.key == currentKey || now - seen.refreshedAt < KEEP_ALIVE_AFTER_MS) continue
            mutexFor(seen.key).withLock {
                withContext(NonCancellable) {
                    val account = tokenStore.account(seen.key) ?: return@withContext
                    if (account.key == tokenStore.currentAccountKey() || now - account.refreshedAt < KEEP_ALIVE_AFTER_MS) return@withContext
                    val response = requestRefresh(account.baseUrl, account.refreshToken) ?: return@withContext
                    val tokens = runCatching { response.body<ApiEnvelope<TokenResponse>>().data }.getOrNull()
                    if (tokens != null) {
                        tokenStore.updateTokensIfMatches(
                            account.key,
                            account.refreshToken,
                            StoredSession(tokens.accessToken, tokens.refreshToken, account.baseUrl),
                        )
                    }
                }
            }
        }
    }

    private suspend fun execute(
        httpMethod: HttpMethod,
        url: String,
        path: String,
        bodyText: String?,
        accessToken: String?,
    ): HttpResponse = with(client) {
        request(url + path) {
            this.method = httpMethod
            accessToken?.let { header("Authorization", "Bearer $it") }
            if (bodyText != null) {
                contentType(ContentType.Application.Json)
                setBody(bodyText)
            }
        }
    }

    companion object {
        /** 按 accountKey 分粒度的续签锁（界面、长连接、后台保活对同一账号串行，不同账号互不阻塞） */
        private val refreshMutexes = mutableMapOf<String, Mutex>()

        private fun mutexFor(accountKey: String): Mutex = withAccountLock {
            refreshMutexes.getOrPut(accountKey) { Mutex() }
        }

        /** 别的账号的续签令牌隔这么久没换过才替它续（服务端 7 天过期） */
        private const val KEEP_ALIVE_AFTER_MS = 4 * 24 * 60 * 60 * 1000L
    }
}
