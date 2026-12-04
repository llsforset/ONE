-- V11：待办重复规则 + 按次完成 + 会话已读位置

-- 待办重复规则：NONE（默认，不重复）/ DAILY / WEEKLY / MONTHLY / YEARLY
ALTER TABLE `record`
    ADD COLUMN repeat_rule VARCHAR(16) NOT NULL DEFAULT 'NONE' COMMENT '待办重复规则：NONE/DAILY/WEEKLY/MONTHLY/YEARLY',
    ADD COLUMN done_dates   TEXT        NULL                COMMENT '重复待办里已完成的那些次（occurrence 起始日期，逗号分隔 yyyy-MM-dd）';

-- 会话已读位置：每人每个会话一条，记已读到的最后一条消息 id；未读数 = 这之后别人发的消息
CREATE TABLE conversation_read (
    id              BIGINT   NOT NULL AUTO_INCREMENT,
    tenant_id       BIGINT   NOT NULL,
    conversation_id BIGINT   NOT NULL,
    member_id       BIGINT   NOT NULL,
    last_read_id    BIGINT   NOT NULL DEFAULT 0 COMMENT '该成员在这个会话里已读到的最后一条消息 id',
    updated_at      DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_cr_conv_member (conversation_id, member_id),
    CONSTRAINT fk_cr_conv FOREIGN KEY (conversation_id) REFERENCES conversation (id) ON DELETE CASCADE,
    CONSTRAINT fk_cr_tenant FOREIGN KEY (tenant_id) REFERENCES tenant (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '会话已读位置';
