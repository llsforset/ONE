package com.lensen.one.data

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlin.time.Clock

/** 一份缓存：保存时间 + 内容，超过有效期不再直接展示 */
@Serializable
private data class CachedList<T>(val savedAt: Long, val items: List<T>)

/**
 * 聊天本地缓存：会话列表与各会话的消息，按账号隔离，切回消息页时先显示缓存再联网刷新。
 * 每次联网都以服务端返回为准覆盖，所以不会留有服务端已清理（3 个月）的消息；退出登录、切换账号时整体清空。
 * 自己删掉的东西另记一份，都在 `deleted` 里：一条条删掉的消息（[hidden]）、在列表里删掉的整个会话的聊天记录（[cleared]）。
 * 那些服务端上还在，只是本地不显示，读缓存时要滤掉。
 * 那一份放在另一个存储里，不跟着缓存清——清了的话，切换一下账号删掉的又都冒出来
 */
class ChatCache(
    private val store: LocalCache,
    // 删掉的记录默认大家共用一份、按账号分开记；假界面另给一份（见 OneRepository）
    private val deleted: LocalCache = LocalCache("one_chat_deleted"),
    /** 命名空间前缀（区分不同服务器上的同 numeric memberId） */
    private val namespace: () -> String = { "default" },
) {

    private val json = Json { ignoreUnknownKeys = true }
    private val longMap = MapSerializer(Long.serializer(), Long.serializer())

    fun clear() = store.clear()

    fun conversations(memberId: Long): List<ConversationView> =
        decode(memberId, "chats", ConversationView.serializer())

    fun saveConversations(memberId: Long, list: List<ConversationView>) =
        encode(memberId, "chats", ConversationView.serializer(), list)

    /** 缓存着的消息，不含自己删掉的那几条（见 [hidden]、[cleared]） */
    fun messages(memberId: Long, conversationId: Long): List<MessageView> =
        decode(memberId, "msgs.$conversationId", MessageView.serializer()).withoutHidden(memberId, conversationId)

    /** replace=true 用服务端全量覆盖（sinceId=0 的首次拉取）；否则在尾部追加新消息 */
    fun saveMessages(memberId: Long, conversationId: Long, fresh: List<MessageView>, replace: Boolean) {
        val merged = if (replace) fresh else (messages(memberId, conversationId) + fresh).distinctBy { it.id }
        encode(memberId, "msgs.$conversationId", MessageView.serializer(), merged.takeLast(MAX_MESSAGES))
    }

    /**
     * 这个人在这个会话里自己删掉的消息 id。只是本地不显示：服务端上那条还在（到期照旧清理），对方照样看得到。
     * 不设有效期——服务端上那条还在多久，这里就要记多久，不然它会重新冒出来
     */
    fun hidden(memberId: Long, conversationId: Long): Set<Long> {
        val raw = deleted.read(hiddenKey(memberId, conversationId)) ?: return emptySet()
        return try {
            json.decodeFromString(ListSerializer(Long.serializer()), raw).toSet()
        } catch (_: Exception) {
            emptySet()
        }
    }

    fun hide(memberId: Long, conversationId: Long, messageId: Long) =
        saveHidden(memberId, conversationId, hidden(memberId, conversationId) + messageId)

    /** 全量拉取之后对一遍：服务端上已经没有的（到期清理了）不用再记着 */
    fun pruneHidden(memberId: Long, conversationId: Long, stillOnServer: Set<Long>) {
        saveHidden(memberId, conversationId, hidden(memberId, conversationId).intersect(stillOnServer))
    }

    /**
     * 这个人在列表里删掉过聊天记录的会话：会话 id → 删的时候最后一条消息的 id（会话里还没有消息时是 0）。
     * 那个会话里这一条及之前的消息都不显示了（等于把聊天记录清空）；会话本身还在列表里，
     * 来了新的消息（id 比记着的大）照常显示。同样只是本地，服务端上都在、对方照样看得到。
     * 这个一直记着不清理：不然记的没了，那一批又都冒出来
     */
    fun cleared(memberId: Long): Map<Long, Long> {
        val raw = deleted.read(clearedKey(memberId)) ?: return emptyMap()
        return try {
            json.decodeFromString(longMap, raw)
        } catch (_: Exception) {
            emptyMap()
        }
    }

    /** 这个会话的聊天记录被整个删过的话，删到了哪一条；没删过是 0 */
    fun clearedUpto(memberId: Long, conversationId: Long): Long = cleared(memberId)[conversationId] ?: 0L

    /** 在列表里删掉一个会话的聊天记录：记下「删到了 [upToMessageId] 这一条」（只往前推，避免空预览时回退到 0） */
    fun clearConversation(memberId: Long, conversationId: Long, upToMessageId: Long) {
        val current = cleared(memberId)
        val merged = maxOf(current[conversationId] ?: 0L, upToMessageId)
        saveCleared(memberId, current + (conversationId to merged))
    }

    /** 删掉的记录整个作废（假界面用：它的数据每次进来都重新生成，上一次在里面删掉的不算数，见 App 的启动流程） */
    fun forgetDeleted() = deleted.clear()

    private fun saveHidden(memberId: Long, conversationId: Long, ids: Set<Long>) {
        deleted.write(hiddenKey(memberId, conversationId), json.encodeToString(ListSerializer(Long.serializer()), ids.toList()))
    }

    private fun saveCleared(memberId: Long, map: Map<Long, Long>) {
        deleted.write(clearedKey(memberId), json.encodeToString(longMap, map))
    }

    private fun scoped(memberId: Long, suffix: String) = "${namespace()}:$memberId:$suffix"

    private fun hiddenKey(memberId: Long, conversationId: Long) = scoped(memberId, "hidden.$conversationId")

    private fun clearedKey(memberId: Long) = scoped(memberId, "cleared")

    private fun List<MessageView>.withoutHidden(memberId: Long, conversationId: Long): List<MessageView> {
        val gone = hidden(memberId, conversationId)
        val upto = clearedUpto(memberId, conversationId)
        return if (gone.isEmpty() && upto <= 0L) this else filterNot { it.id in gone || it.id <= upto }
    }

    private fun <T> decode(memberId: Long, name: String, serializer: KSerializer<T>): List<T> {
        val raw = store.read(scoped(memberId, name)) ?: return emptyList()
        return try {
            val cached = json.decodeFromString(CachedList.serializer(serializer), raw)
            if (Clock.System.now().toEpochMilliseconds() - cached.savedAt > MAX_AGE_MILLIS) emptyList() else cached.items
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun <T> encode(memberId: Long, name: String, serializer: KSerializer<T>, list: List<T>) {
        val cached = CachedList(Clock.System.now().toEpochMilliseconds(), list)
        store.write(scoped(memberId, name), json.encodeToString(CachedList.serializer(serializer), cached))
    }

    private companion object {
        /** 缓存超过一天不再直接展示，以服务端为准 */
        const val MAX_AGE_MILLIS = 24 * 60 * 60 * 1000L
        const val MAX_MESSAGES = 300
    }
}
