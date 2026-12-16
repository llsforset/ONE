package com.lensen.one.server.controller

import com.lensen.one.server.common.ApiResponse
import com.lensen.one.server.dto.ConversationView
import com.lensen.one.server.dto.CreateConversationBody
import com.lensen.one.server.dto.MessageView
import com.lensen.one.server.dto.ReadBody
import com.lensen.one.server.dto.SendMessageBody
import com.lensen.one.server.security.SecurityUtils
import com.lensen.one.server.service.ChatService
import com.lensen.one.server.service.FileStorageService
import jakarta.validation.Valid
import org.springframework.core.io.FileSystemResource
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/chat")
class ChatController(
    private val chatService: ChatService,
    private val fileStorageService: FileStorageService,
) {

    /** 会话列表（永久保留，按最近消息排序） */
    @GetMapping("/conversations")
    fun conversations(): ApiResponse<List<ConversationView>> = ApiResponse.ok(chatService.conversations())

    /** 按对方聊天 ID 建立会话（已存在则返回现有） */
    @PostMapping("/conversations")
    fun createConversation(@Valid @RequestBody req: CreateConversationBody): ApiResponse<ConversationView> =
        ApiResponse.ok(chatService.getOrCreateConversation(req.peerChatId))

    /** 标记已读：打开会话、或停在会话里收到新消息时，把已读位置挪到 messageId */
    @PutMapping("/conversations/{id}/read")
    fun markRead(@PathVariable id: Long, @RequestBody req: ReadBody): ApiResponse<Unit> {
        chatService.markRead(id, req.messageId)
        return ApiResponse.ok()
    }

    /** 增量拉取消息（sinceId=0 全量）；服务器清理后本地同步消失 */
    @GetMapping("/messages")
    fun messages(
        @RequestParam conversationId: Long,
        @RequestParam(required = false, defaultValue = "0") sinceId: Long,
    ): ApiResponse<List<MessageView>> = ApiResponse.ok(chatService.messages(conversationId, sinceId))

    @PostMapping("/messages")
    fun send(@Valid @RequestBody req: SendMessageBody): ApiResponse<MessageView> =
        ApiResponse.ok(chatService.send(req.conversationId, req))

    /** 聊天图片（鉴权：只有会话双方且同租户能取） */
    @GetMapping("/messages/{id}/image")
    fun image(@PathVariable id: Long): ResponseEntity<FileSystemResource> =
        serveMedia(chatService.messageImage(id))

    /** 聊天语音（同样只有会话双方且同租户能取，FileSystemResource 原生支持 Range） */
    @GetMapping("/messages/{id}/audio")
    fun audio(@PathVariable id: Long): ResponseEntity<FileSystemResource> =
        serveMedia(chatService.messageAudio(id))

    private fun serveMedia(path: String): ResponseEntity<FileSystemResource> {
        val file = fileStorageService.openForRead(path, SecurityUtils.principal().tenantId)
        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType(fileStorageService.mimeOf(path)))
            .header("Cache-Control", "private, max-age=3600")
            .header("X-Content-Type-Options", "nosniff")
            .body(FileSystemResource(file))
    }
}
