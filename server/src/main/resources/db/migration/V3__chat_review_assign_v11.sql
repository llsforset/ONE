-- V3：V1.1 改版 —— 用户聊天ID / 审核分配 / 会话与消息 / 账单字段放宽 / 渠道种子

-- 每个成员一个聊天 ID（「我」页可见，用于被加会话）
ALTER TABLE member
    ADD COLUMN chat_id CHAR(8) NULL COMMENT '聊天 ID，8 位大写字母数字',
    ADD UNIQUE KEY uk_member_chat_id (chat_id);

-- 存量成员回填聊天 ID（8 位随机大写十六进制；MySQL 9 已移除 MD5，改用 RANDOM_BYTES）
UPDATE member SET chat_id = UPPER(HEX(RANDOM_BYTES(4))) WHERE chat_id IS NULL;

-- 审核分配：某成员的提交由哪个管理员审核（NULL admin 视为未指派则删行）
CREATE TABLE reviewer_assignment (
    id         BIGINT   NOT NULL AUTO_INCREMENT,
    tenant_id  BIGINT   NOT NULL,
    member_id  BIGINT   NOT NULL COMMENT '提交人',
    admin_id   BIGINT   NOT NULL COMMENT '审核管理员',
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_ra_member (member_id),
    CONSTRAINT fk_ra_tenant FOREIGN KEY (tenant_id) REFERENCES tenant (id) ON DELETE CASCADE,
    CONSTRAINT fk_ra_member FOREIGN KEY (member_id) REFERENCES member (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '审核分配（member → admin）';

-- 聊天会话（永不主动删除；member_low < member_high 保证唯一对）
CREATE TABLE conversation (
    id          BIGINT  NOT NULL AUTO_INCREMENT,
    tenant_id   BIGINT  NOT NULL,
    member_low  BIGINT  NOT NULL,
    member_high BIGINT  NOT NULL,
    created_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_conv_pair (member_low, member_high),
    CONSTRAINT fk_conv_tenant FOREIGN KEY (tenant_id) REFERENCES tenant (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '聊天会话（永久保留，消息内容定期清理）';

-- 聊天消息（3 个月硬清理，无痕迹）
CREATE TABLE message (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    tenant_id       BIGINT       NOT NULL,
    conversation_id BIGINT       NOT NULL,
    sender_id       BIGINT       NOT NULL,
    content         VARCHAR(500) NOT NULL,
    created_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_msg_conv_time (conversation_id, created_at),
    CONSTRAINT fk_msg_conv FOREIGN KEY (conversation_id) REFERENCES conversation (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '聊天消息（3 个月自动清理）';

-- 成员提交的账单不再带人物/渠道（审批时管理员补），放宽为可空
ALTER TABLE `record`
    MODIFY COLUMN person_id  BIGINT NULL COMMENT '对方人物（成员提交后待管理员审批补齐）',
    MODIFY COLUMN channel_id BIGINT NULL COMMENT '渠道（管理员审批时选定：花呗/信用卡）';

-- 渠道种子：为存量租户补 花呗 / 信用卡（新建租户在代码里播种同名渠道）
INSERT INTO channel (tenant_id, name, created_by)
SELECT t.id, '花呗', t.id FROM tenant t
WHERE NOT EXISTS (SELECT 1 FROM channel c WHERE c.tenant_id = t.id AND c.name = '花呗');
INSERT INTO channel (tenant_id, name, created_by)
SELECT t.id, '信用卡', t.id FROM tenant t
WHERE NOT EXISTS (SELECT 1 FROM channel c WHERE c.tenant_id = t.id AND c.name = '信用卡');
