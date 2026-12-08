-- V17：账单的收款方（手输，选填）
--   record.payee 记在这一笔账上；payee 表是这个团队输入过的收款方名单（预选用），删名单里的条目不影响账单
ALTER TABLE `record`
    ADD COLUMN payee VARCHAR(64) NULL COMMENT '收款方（手输，选填）' AFTER remark;

CREATE TABLE payee (
    id          BIGINT      NOT NULL AUTO_INCREMENT,
    tenant_id   BIGINT      NOT NULL,
    name        VARCHAR(64) NOT NULL,
    last_used   DATETIME(3) NOT NULL COMMENT '最近一次记在账单上的时间（毫秒：同一秒里记的两个也要分出先后），名单按它倒着排',
    created_by  BIGINT      NOT NULL,
    created_at  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_payee_tenant_name (tenant_id, name),
    CONSTRAINT fk_payee_tenant FOREIGN KEY (tenant_id) REFERENCES tenant (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '收款方名单（输入过的，预选用）';

-- 从关联人预选里删掉的手写姓名记在这里：账单上不受影响，再输入一次就回到名单
ALTER TABLE person
    ADD COLUMN hidden TINYINT(1) NOT NULL DEFAULT 0 COMMENT '从关联人预选里删掉了';
