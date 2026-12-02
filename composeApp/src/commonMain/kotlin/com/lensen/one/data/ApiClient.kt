package com.lensen.one.data

import io.ktor.client.HttpClient
import io.ktor.client.call.body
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString

const val DEFAULT_BASE_URL = "http://10.0.2.2:8090" // Android 模拟器访问宿主机

/**
 * API 客户端：
 * - 自动带 Bearer Token
 * - 401 时自动用 refreshToken 续签并重放一次原请求；续签失败抛 SessionExpiredException
 * - 业务错误（code != 0）统一抛 ApiException
 * - 请求体为 @Serializable DTO，在调用侧（inline、reified）序列化为 JSON 字符串发送
 */
class ApiClient(val tokenStore: TokenStore) {

    var baseUrl: String = tokenStore.read()?.baseUrl ?: DEFAULT_BASE_URL

    @PublishedApi
    internal val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    /** 并发 401 时只允许一个协程刷新令牌 */
    private val refreshMutex = Mutex()

    private val client = HttpClient {
        install(ContentNegotiation) { json(json) }
        expectSuccess = false
    }

    suspend inline fun <reified T> get(path: String): ApiEnvelope<T> =
        runWithRefresh<T>(HttpMethod.Get, path, null, typeInfo<ApiEnvelope<T>>())

    suspend inline fun <reified T, reified B> post(path: String, body: B): ApiEnvelope<T> =
        runWithRefresh<T>(HttpMethod.Post, path, json.encodeToString(body), typeInfo<ApiEnvelope<T>>())

    suspend inline fun <reified T> delete(path: String): ApiEnvelope<T> =
        runWithRefresh<T>(HttpMethod.Delete, path, null, typeInfo<ApiEnvelope<T>>())

    suspend inline fun <reified T, reified B> put(path: String, body: B): ApiEnvelope<T> =
        runWithRefresh<T>(HttpMethod.Put, path, json.encodeToString(body), typeInfo<ApiEnvelope<T>>())

    /** 循环实现 401 重试（inline 函数不能递归，故拆为非 inline 循环） */
    @PublishedApi
    internal suspend fun <T> runWithRefresh(
        httpMethod: HttpMethod,
        path: String,
        bodyText: String?,
        responseType: TypeInfo,
    ): ApiEnvelope<T> {
        var retried = false
        while (true) {
            val response = execute(httpMethod, path, bodyText)
            if (response.status.value == 401 && !retried) {
                // 单飞刷新：并发 401 时只有一个协程真正刷新，其余等锁后直接复用新令牌重试
                refreshMutex.withLock {
                    if (!tryRefresh()) {
                        tokenStore.clear()
                        throw SessionExpiredException()
                    }
                }
                retried = true
                continue
            }
            val envelope = try {
                response.body<ApiEnvelope<T>>(typeInfo = responseType)
            } catch (e: Exception) {
                println("ONE-DBG parse-fail: ${e::class.simpleName}: ${e.message}")
                throw ApiException(50000, "服务返回了无法解析的内容")
            }
            if (envelope.code != 0) throw ApiException(envelope.code, envelope.message)
            return envelope
        }
    }

    private suspend fun execute(httpMethod: HttpMethod, path: String, bodyText: String?): HttpResponse =
        with(client) {
            request(baseUrl + path) {
                this.method = httpMethod
                tokenStore.read()?.let { header("Authorization", "Bearer ${it.accessToken}") }
                if (bodyText != null) {
                    contentType(ContentType.Application.Json)
                    setBody(bodyText)
                }
            }
        }

    /** 下载二进制（账目截图），同样支持 401 续签重试 */
    suspend fun fetchBytes(path: String): ByteArray {
        var retried = false
        while (true) {
            val response = with(client) {
                get(baseUrl + path) {
                    tokenStore.read()?.let { header("Authorization", "Bearer ${it.accessToken}") }
                }
            }
            if (response.status.value == 401 && !retried) {
                refreshMutex.withLock {
                    if (!tryRefresh()) {
                        tokenStore.clear()
                        throw SessionExpiredException()
                    }
                }
                retried = true
                continue
            }
            if (response.status.value != 200) throw ApiException(response.status.value, "下载失败")
            return response.body()
        }
    }

    suspend fun uploadImage(bytes: ByteArray, fileName: String, mime: String): UploadView {
        suspend fun doUpload(): HttpResponse = with(client) {
            post(baseUrl + "/api/uploads") {
                tokenStore.read()?.let { header("Authorization", "Bearer ${it.accessToken}") }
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
        var retried = false
        while (true) {
            val response = doUpload()
            if (response.status.value == 401 && !retried) {
                refreshMutex.withLock {
                    if (!tryRefresh()) {
                        tokenStore.clear()
                        throw SessionExpiredException()
                    }
                }
                retried = true
                continue
            }
            val envelope = try {
                response.body<ApiEnvelope<UploadView>>()
            } catch (_: Exception) {
                throw ApiException(50000, "上传返回无法解析的内容")
            }
            if (envelope.code != 0) throw ApiException(envelope.code, envelope.message)
            return envelope.data ?: throw ApiException(50000, "上传结果为空")
        }
    }

    suspend fun tryRefresh(): Boolean {
        val refresh = tokenStore.read()?.refreshToken ?: return false
        return try {
            val response = with(client) {
                post(baseUrl + "/api/auth/refresh") {
                    contentType(ContentType.Application.Json)
                    setBody(json.encodeToString(RefreshBody.serializer(), RefreshBody(refresh)))
                }
            }
            if (response.status.value != 200) return false
            val tokens = response.body<ApiEnvelope<TokenResponse>>().data ?: return false
            tokenStore.write(StoredSession(tokens.accessToken, tokens.refreshToken, baseUrl))
            true
        } catch (_: Exception) {
            false
        }
    }
}
