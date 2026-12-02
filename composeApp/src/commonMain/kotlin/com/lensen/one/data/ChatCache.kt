package com.lensen.one.data

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.time.Clock

/** 一份缓存：保存时间 + 内容，超过有效期不再直接展示 */
@Serializable
private data class CachedList<T>(val savedAt: Long, val items: List<T>)

/**
 * 聊天本地缓存：会话列表与各会话的消息，按账号隔离，切回消息页时先显示缓存再联网刷新。
 * 每次联网都以服务端返回为准覆盖，所以不会留有服务端已清理（3 个月）的消息；退出登录时整体清空。
 */
class ChatCache(private val store: LocalCache) {

    private val json = Json { ignoreUnknownKeys = true }

    fun clear() = store.clear()

    fun conversations(memberId: Long): List<ConversationView> =
        decode(memberId, "chats", ConversationView.serializer())

    fun saveConversations(memberId: Long, list: List<ConversationView>) =
        encode(memberId, "chats", ConversationView.serializer(), list)

    fun messages(memberId: Long, conversationId: Long): List<MessageView> =
        decode(memberId, "msgs.$conversationId", MessageView.serializer())

    /** replace=true 用服务端全量覆盖（sinceId=0 的首次拉取）；否则在尾部追加新消息 */
    fun saveMessages(memberId: Long, conversationId: Long, fresh: List<MessageView>, replace: Boolean) {
        val merged = if (replace) fresh else (messages(memberId, conversationId) + fresh).distinctBy { it.id }
        encode(memberId, "msgs.$conversationId", MessageView.serializer(), merged.takeLast(MAX_MESSAGES))
    }

    private fun <T> decode(memberId: Long, name: String, serializer: KSerializer<T>): List<T> {
        val raw = store.read("$memberId:$name") ?: return emptyList()
        return try {
            val cached = json.decodeFromString(CachedList.serializer(serializer), raw)
            if (Clock.System.now().toEpochMilliseconds() - cached.savedAt > MAX_AGE_MILLIS) emptyList() else cached.items
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun <T> encode(memberId: Long, name: String, serializer: KSerializer<T>, list: List<T>) {
        val cached = CachedList(Clock.System.now().toEpochMilliseconds(), list)
        store.write("$memberId:$name", json.encodeToString(CachedList.serializer(serializer), cached))
    }

    private companion object {
        /** 缓存超过一天不再直接展示，以服务端为准 */
        const val MAX_AGE_MILLIS = 24 * 60 * 60 * 1000L
        const val MAX_MESSAGES = 300
    }
}
