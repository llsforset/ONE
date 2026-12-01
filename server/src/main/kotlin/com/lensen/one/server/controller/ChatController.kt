package com.lensen.one.server.controller

import com.lensen.one.server.common.ApiResponse
import com.lensen.one.server.dto.ConversationView
import com.lensen.one.server.dto.CreateConversationBody
import com.lensen.one.server.dto.MessageView
import com.lensen.one.server.dto.SendMessageBody
import com.lensen.one.server.service.ChatService
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/chat")
class ChatController(private val chatService: ChatService) {

    /** 会话列表（永久保留，按最近消息排序） */
    @GetMapping("/conversations")
    fun conversations(): ApiResponse<List<ConversationView>> = ApiResponse.ok(chatService.conversations())

    /** 按对方聊天 ID 建立会话（已存在则返回现有） */
    @PostMapping("/conversations")
    fun createConversation(@Valid @RequestBody req: CreateConversationBody): ApiResponse<ConversationView> =
        ApiResponse.ok(chatService.getOrCreateConversation(req.peerChatId))

    /** 增量拉取消息（sinceId=0 全量）；服务器清理后本地同步消失 */
    @GetMapping("/messages")
    fun messages(
        @RequestParam conversationId: Long,
        @RequestParam(required = false, defaultValue = "0") sinceId: Long,
    ): ApiResponse<List<MessageView>> = ApiResponse.ok(chatService.messages(conversationId, sinceId))

    @PostMapping("/messages")
    fun send(@Valid @RequestBody req: SendMessageBody): ApiResponse<MessageView> =
        ApiResponse.ok(chatService.send(req.conversationId, req.content))
}
