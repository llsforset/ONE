package com.lensen.one.server.service

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper
import com.lensen.one.server.common.ApiException
import com.lensen.one.server.common.ErrorCode
import com.lensen.one.server.dto.ReviewAssignmentView
import com.lensen.one.server.entity.Member
import com.lensen.one.server.entity.ReviewAssignment
import com.lensen.one.server.mapper.MemberMapper
import com.lensen.one.server.mapper.ReviewAssignmentMapper
import com.lensen.one.server.security.SecurityUtils
import org.springframework.dao.DuplicateKeyException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * 审核分配：把某成员的提交指派给某管理员审核。
 * 未指派的成员 → 所有管理员可审；已指派 → pending 仅对应管理员可见；审核完成后所有管理员可见。
 */
@Service
class ReviewAssignmentService(
    private val reviewAssignmentMapper: ReviewAssignmentMapper,
    private val memberMapper: MemberMapper,
) {
    /** 全租户的分配关系 + 成员/管理员名字（管理员视角） */
    fun list(): List<ReviewAssignmentView> {
        SecurityUtils.requireBillAccess()
        val tenantId = SecurityUtils.principal().tenantId
        val members = memberMapper.selectList(
            QueryWrapper<Member>().eq("tenant_id", tenantId).orderByAsc("id")
        )
        val memberById = members.associateBy { it.id!! }
        val assignments = reviewAssignmentMapper.selectList(QueryWrapper<ReviewAssignment>())
            .associate { it.memberId to it.adminId }
        return members.map { m ->
            val adminId = assignments[m.id]?.takeIf { memberById[it]?.role == com.lensen.one.server.entity.Role.ADMIN }
            val admin = adminId?.let { memberById[it] }
            ReviewAssignmentView(
                memberId = m.id!!,
                memberName = m.displayName,
                adminId = adminId,
                adminName = admin?.displayName,
            )
        }
    }

    /** 指派/变更/取消（adminId=null 取消指派）；变更即时生效，但不重归类存量 pending 项（按需求只影响新提交） */
    @Transactional
    fun assign(memberId: Long, adminId: Long?) {
        SecurityUtils.requireBillAccess()
        val tenantId = SecurityUtils.principal().tenantId
        val member = memberMapper.selectById(memberId)
            ?.takeIf { it.tenantId == tenantId }
            ?: throw ApiException(ErrorCode.NOT_FOUND, "成员不存在")

        val existing = reviewAssignmentMapper.selectOne(
            QueryWrapper<ReviewAssignment>().eq("member_id", memberId)
        )

        if (adminId == null) {
            existing?.let { reviewAssignmentMapper.deleteById(it.id!!) }
            return
        }

        val admin = memberMapper.selectById(adminId)
            ?.takeIf { it.tenantId == tenantId && it.role == com.lensen.one.server.entity.Role.ADMIN }
            ?: throw ApiException(ErrorCode.BAD_REQUEST, "指定的审核人必须是本租户管理员")

        if (memberId == adminId) throw ApiException(ErrorCode.BAD_REQUEST, "不能把自己指派给自己审核")

        if (existing == null) {
            try {
                reviewAssignmentMapper.insert(ReviewAssignment().apply {
                    this.memberId = memberId
                    this.adminId = adminId
                })
            } catch (_: DuplicateKeyException) {
                reviewAssignmentMapper.selectOne(QueryWrapper<ReviewAssignment>().eq("member_id", memberId))?.let { row ->
                    row.adminId = adminId
                    reviewAssignmentMapper.updateById(row)
                }
            }
        } else {
            existing.adminId = adminId
            reviewAssignmentMapper.updateById(existing)
        }
    }
}
