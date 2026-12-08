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
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.decodeFromJsonElement


/**
 * API 客户端：
 * - 自动带 Bearer Token
 * - 401 时自动用 refreshToken 续签并重放一次原请求；续签被服务端拒绝才算登录失效，抛 SessionExpiredException
 * - 业务错误（code != 0）统一抛 ApiException
 * - 请求体为 @Serializable DTO，在调用侧（inline、reified）序列化为 JSON 字符串发送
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
        val response = authorized("$httpMethod $path") { token -> execute(httpMethod, path, bodyText, token) }
        val envelope = try {
            response.body<ApiEnvelope<T>>(typeInfo = responseType)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.d("net", "parse-fail [$path] ${e::class.simpleName}: ${e.message}")
            throw ApiException(50000, "服务返回了无法解析的内容")
        }
        if (envelope.code != 0) throw ApiException(envelope.code, envelope.message)
        return envelope
    }

    /** 下载二进制（账目截图、安装包），同样支持 401 续签重试 */
    suspend fun fetchBytes(path: String): ByteArray {
        if (useDecoy) return DecoyBackend.bytes(path)
        val response = authorized("GET $path") { token ->
            with(client) {
                get(baseUrl + path) {
                    token?.let { header("Authorization", "Bearer $it") }
                }
            }
        }
        if (response.status.value != 200) throw ApiException(response.status.value, "下载失败")
        return response.body()
    }

    suspend fun uploadImage(bytes: ByteArray, fileName: String, mime: String): UploadView {
        if (useDecoy) return UploadView("decoy/$fileName", mime).also { DecoyBackend.keepUpload(it.path, bytes) }
        val response = authorized("POST /api/uploads") { token ->
            with(client) {
                post(baseUrl + "/api/uploads") {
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
            AppLog.d("net", "upload-parse-fail ${e::class.simpleName}: ${e.message}")
            throw ApiException(50000, "上传返回无法解析的内容")
        }
        if (envelope.code != 0) throw ApiException(envelope.code, envelope.message)
        return envelope.data ?: throw ApiException(50000, "上传结果为空")
    }

    // ---------- 会话 ----------

    private enum class RefreshResult { OK, EXPIRED, UNAVAILABLE }

    /**
     * 带会话执行一次请求；返回 401 时续签一次并重试。
     * 请求进行中页面被切走（协程被取消）属于正常情况，原样抛出取消，不当作失败。
     */
    private suspend fun authorized(tag: String, request: suspend (accessToken: String?) -> HttpResponse): HttpResponse {
        var retried = false
        while (true) {
            val used = tokenStore.read()?.accessToken
            val response = try {
                request(used)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.d("net", "request-fail [$tag] ${e::class.simpleName}: ${e.message}")
                throw e
            }
            if (response.status.value != 401 || retried) return response
            when (refreshMutex.withLock { refreshSession(used) }) {
                RefreshResult.OK -> retried = true
                RefreshResult.EXPIRED -> {
                    tokenStore.clear()
                    throw SessionExpiredException()
                }
                // 网络/服务端暂时不可用：会话保留，本次请求按失败处理
                RefreshResult.UNAVAILABLE -> throw ApiException(50301, "网络异常，请检查网络")
            }
        }
    }

    /**
     * 用 refreshToken 换新令牌，必须在 [refreshMutex] 内调用。
     * - 等锁期间已被别的请求续过：直接用新令牌重试
     * - 续期不可被调用方取消：服务端一旦轮换旧令牌，新令牌必须落盘，
     *   否则下次拿旧令牌来续会被判定为令牌被盗，全部登录被吊销
     * - 只有服务端明确拒绝（401/403）才算登录失效；网络异常不等于登录失效
     */
    private suspend fun refreshSession(staleAccessToken: String?): RefreshResult {
        val current = tokenStore.read() ?: return RefreshResult.EXPIRED
        if (current.accessToken != staleAccessToken) return RefreshResult.OK
        return withContext(NonCancellable) {
            try {
                val response = with(client) {
                    post(baseUrl + "/api/auth/refresh") {
                        contentType(ContentType.Application.Json)
                        setBody(json.encodeToString(RefreshBody.serializer(), RefreshBody(current.refreshToken)))
                    }
                }
                when {
                    response.status.value == 200 -> {
                        val tokens = response.body<ApiEnvelope<TokenResponse>>().data
                        if (tokens == null) {
                            AppLog.d("net", "refresh-fail: 响应缺少数据")
                            RefreshResult.UNAVAILABLE
                        } else {
                            tokenStore.write(StoredSession(tokens.accessToken, tokens.refreshToken, baseUrl))
                            RefreshResult.OK
                        }
                    }
                    response.status.value == 401 || response.status.value == 403 -> {
                        AppLog.d("net", "refresh-rejected: http ${response.status.value}")
                        RefreshResult.EXPIRED
                    }
                    else -> {
                        AppLog.d("net", "refresh-fail: http ${response.status.value}")
                        RefreshResult.UNAVAILABLE
                    }
                }
            } catch (e: Exception) {
                AppLog.d("net", "refresh-fail ${e::class.simpleName}: ${e.message}")
                RefreshResult.UNAVAILABLE
            }
        }
    }

    private suspend fun execute(httpMethod: HttpMethod, path: String, bodyText: String?, accessToken: String?): HttpResponse =
        with(client) {
            request(baseUrl + path) {
                this.method = httpMethod
                accessToken?.let { header("Authorization", "Bearer $it") }
                if (bodyText != null) {
                    contentType(ContentType.Application.Json)
                    setBody(bodyText)
                }
            }
        }

    companion object {
        /**
         * 续签的锁必须全 App 共用，不能每个 ApiClient 各拿一把：界面和长连接服务各有一个 ApiClient，
         * 各锁各的会同时拿同一个旧令牌去续签，服务端把第二次当成「令牌被盗」，吊销这个账号的全部登录。
         * 共用一把锁时，后来的等前者续完，直接用新令牌重试
         */
        private val refreshMutex = Mutex()
    }
}
