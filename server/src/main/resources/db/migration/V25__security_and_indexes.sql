-- V25：安全加固与索引补全
-- 1. member 增加 token_version（改密/改角色/吊销时递增，立即令旧 Access Token 失效）
--    与 push_alias（128-bit 不可预测随机推送别名，杜绝 EMAS 按自增 memberId 枚举窃听推送）
-- 2. 清理悬空的 reviewer_assignment（管理员已被删或降级）并补外键 ON DELETE CASCADE
-- 3. 补充高频查询与定时清理缺失索引

ALTER TABLE member
    ADD COLUMN token_version INT NOT NULL DEFAULT 0 COMMENT '令牌版本：改密/改角色/吊销时递增，立即失效旧访问令牌',
    ADD COLUMN push_alias CHAR(32) NULL COMMENT '推送随机别名（32位十六进制，防止按自增ID枚举窃听推送）';

UPDATE member SET push_alias = LOWER(HEX(RANDOM_BYTES(16))) WHERE push_alias IS NULL;

ALTER TABLE member
    MODIFY COLUMN push_alias CHAR(32) NOT NULL COMMENT '推送随机别名（32位十六进制，防止按自增ID枚举窃听推送）',
    ADD UNIQUE KEY uk_member_push_alias (push_alias);

-- 清理被指派管理员已不存在或已降级为普通成员的悬空分配行，再补外键
DELETE ra FROM reviewer_assignment ra
LEFT JOIN member m ON m.id = ra.admin_id
WHERE m.id IS NULL OR m.role <> 'ADMIN';

ALTER TABLE reviewer_assignment
    ADD CONSTRAINT fk_ra_admin FOREIGN KEY (admin_id) REFERENCES member (id) ON DELETE CASCADE;

-- 补充缺失的业务查询与定时任务索引
ALTER TABLE `record`
    ADD KEY idx_record_occur_remind (reminded_at_occur, occur_at),
    ADD KEY idx_record_tenant_repay (tenant_id, repay_at),
    ADD KEY idx_record_tenant_member (tenant_id, member_id, created_at);

ALTER TABLE message
    ADD KEY idx_msg_created_at (created_at),
    ADD KEY idx_msg_conv_id (conversation_id, id);

ALTER TABLE conversation_read
    ADD KEY idx_cr_tenant_member (tenant_id, member_id);

ALTER TABLE refresh_token
    ADD KEY idx_refresh_expires (expires_at);
