package com.lensen.one.server.service

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper
import com.lensen.one.server.dto.PayeeView
import com.lensen.one.server.entity.Payee
import com.lensen.one.server.mapper.PayeeMapper
import com.lensen.one.server.security.SecurityUtils
import org.springframework.dao.DuplicateKeyException
import org.springframework.stereotype.Service
import java.time.LocalDateTime

/**
 * 收款方名单：这个团队里输入过的收款方，记一笔时预选用，最近用过的在前。
 * 账单上记的是当时输入的名字（record.payee），名单只是预选：删掉一条不影响任何账单
 */
@Service
class PayeeService(private val payeeMapper: PayeeMapper) {

    /** 名单：最近用过的在前（时间精确到毫秒，同一毫秒里后加的在前） */
    fun list(): List<PayeeView> {
        SecurityUtils.requireBillAccess()
        return payeeMapper.selectList(QueryWrapper<Payee>().orderByDesc("last_used").orderByDesc("id"))
            .map { PayeeView(it.id!!, it.name) }
    }

    /** 从名单里删掉一个：账单上记着的收款方不变 */
    fun remove(id: Long) {
        SecurityUtils.requireBillAccess()
        payeeMapper.deleteById(id)
    }

    /** 规范一下输入的收款方：去掉首尾空白、最多 64 个字；没填返回 null */
    fun normalize(rawName: String?): String? = rawName?.trim()?.take(64)?.takeIf { it.isNotEmpty() }

    /**
     * 记账时用到了这个收款方：名单里没有就加上，有就把「最近使用」挪到现在（排到最上面）。
     * 调用方先把 name 规范过（[normalize]）
     */
    fun touch(name: String) {
        val now = LocalDateTime.now()
        val existing = payeeMapper.selectOne(QueryWrapper<Payee>().eq("name", name))
        if (existing != null) {
            existing.lastUsed = now
            payeeMapper.updateById(existing)
            return
        }
        try {
            payeeMapper.insert(Payee().apply {
                this.name = name
                lastUsed = now
                createdBy = SecurityUtils.memberId()
            })
        } catch (_: DuplicateKeyException) {
            // 并发下刚被别人加进去：只把时间挪到现在
            payeeMapper.update(null, UpdateWrapper<Payee>().eq("name", name).set("last_used", now))
        }
    }
}
