package com.lensen.one.server.service

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper
import com.lensen.one.server.common.ApiException
import com.lensen.one.server.common.ErrorCode
import com.lensen.one.server.dto.FeedbackView
import com.lensen.one.server.entity.Feedback
import com.lensen.one.server.entity.FeedbackSeen
import com.lensen.one.server.entity.Member
import com.lensen.one.server.mapper.FeedbackMapper
import com.lensen.one.server.mapper.FeedbackSeenMapper
import com.lensen.one.server.mapper.MemberMapper
import com.lensen.one.server.push.pushAfterCommit
import com.lensen.one.server.push.PushService
import com.lensen.one.server.security.SecurityUtils
import org.springframework.dao.DuplicateKeyException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Duration
import java.time.LocalDateTime

/** 反馈内容的规范写法：去掉首尾空白；最多 [MAX] 个字（按字符数算，一个表情也算一个） */
object FeedbackText {
    const val MAX = 1000

    /** 没填（只有空白）时返回 null */
    fun normalize(raw: String): String? = raw.trim().take(MAX).takeIf { it.isNotEmpty() }
}

/**
 * 使用反馈（「我 → 使用反馈」）：谁都能提，提了能看自己提过的；管理员看得到本团队所有人提的。
 * 有人提了意见，管理员的 App 里「我」上有个红点（见 [unreadCount]）：打开使用反馈看过了才消掉。
 * 和记账 / 报销视图无关：两种视图里都有这个入口，假界面里没有
 */
@Service
class FeedbackService(
    private val feedbackMapper: FeedbackMapper,
    private val feedbackSeenMapper: FeedbackSeenMapper,
    private val memberMapper: MemberMapper,
    private val pushService: PushService,
) {
    /** 提交一条。刚提过一模一样的一条（一分钟内）不算，连点两下不会出两条 */
    @Transactional
    fun submit(raw: String): FeedbackView {
        val content = FeedbackText.normalize(raw)
            ?: throw ApiException(ErrorCode.BAD_REQUEST, "请填写反馈内容")
        val me = SecurityUtils.memberId()
        val now = LocalDateTime.now()
        val latest = feedbackMapper.selectOne(
            QueryWrapper<Feedback>().eq("member_id", me).orderByDesc("created_at").orderByDesc("id").last("LIMIT 1")
        )
        if (latest != null && latest.content == content && withinMinute(latest.createdAt, now)) {
            throw ApiException(ErrorCode.BAD_REQUEST, "刚刚已经提过这条了")
        }
        val row = Feedback().apply {
            memberId = me
            this.content = content
            createdAt = now
        }
        feedbackMapper.insert(row)
        val admin = SecurityUtils.isAdmin()
        // 管理员自己提的：自己这边不该因为这一条亮红点
        if (admin) markSeen(row.id!!)
        // 本团队管理员的 App 马上重新数「没看过的反馈」。等事务提交之后再发：提交前发的话对方来数，这一条还没在里面
        pushAfterCommit { pushService.feedbackAdded(SecurityUtils.principal().tenantId, listOf(me)) }
        return view(row, memberMapper.selectById(me), showRealName = admin)
    }

    /** 反馈列表：最新的在前，最多 [LIST_LIMIT] 条。管理员是本团队全部人的（带昵称和名称备注）；成员只有自己的 */
    fun list(): List<FeedbackView> {
        val admin = SecurityUtils.isAdmin()
        val rows = feedbackMapper.selectList(
            QueryWrapper<Feedback>()
                .let { if (admin) it else it.eq("member_id", SecurityUtils.memberId()) }
                .orderByDesc("created_at")
                .orderByDesc("id")
                .last("LIMIT $LIST_LIMIT")
        )
        if (rows.isEmpty()) return emptyList()
        val members = memberMapper.selectBatchIds(rows.map { it.memberId }.distinct()).associateBy { it.id!! }
        return rows.map { view(it, members[it.memberId], showRealName = admin) }
    }

    /** 还没看过的反馈有几条（给管理员「我」上的红点用）。成员没有红点，返回 0 */
    fun unreadCount(): Int {
        if (!SecurityUtils.isAdmin()) return 0
        val seen = feedbackSeenMapper.selectById(SecurityUtils.memberId())?.seenId ?: 0L
        return feedbackMapper.selectCount(QueryWrapper<Feedback>().gt("id", seen))?.toInt() ?: 0
    }

    /** 看过了：记下看到过的最后一条。只往前记，不往回退 */
    fun markSeen(maxId: Long) {
        if (!SecurityUtils.isAdmin() || maxId <= 0) return
        val me = SecurityUtils.memberId()
        val row = feedbackSeenMapper.selectById(me)
        when {
            // 第一次看：记一行。同一瞬间在两台设备上都打开了这个页面的话，后插的那一台会撞主键，改成更新就行
            row == null -> try {
                feedbackSeenMapper.insert(FeedbackSeen().apply { memberId = me; seenId = maxId })
            } catch (_: DuplicateKeyException) {
                advance(me, maxId)
            }
            row.seenId < maxId -> advance(me, maxId)
        }
    }

    private fun advance(memberId: Long, maxId: Long) {
        feedbackSeenMapper.update(
            null,
            UpdateWrapper<FeedbackSeen>().eq("member_id", memberId).lt("seen_id", maxId).set("seen_id", maxId),
        )
    }

    private fun view(row: Feedback, member: Member?, showRealName: Boolean) = FeedbackView(
        id = row.id!!,
        memberId = row.memberId,
        // 账号删了，反馈随外键一起去掉（V21），所以名字理论上都在；真查不到就说已删除
        memberName = member?.displayName ?: "已删除的账号",
        memberRealName = if (showRealName) member?.realName?.takeIf { it.isNotBlank() } else null,
        content = row.content,
        createdAt = row.createdAt ?: LocalDateTime.now(),
    )

    private fun withinMinute(from: LocalDateTime?, to: LocalDateTime): Boolean =
        from != null && Duration.between(from, to).seconds < 60

    private companion object {
        const val LIST_LIMIT = 200
    }
}
