-- V21：使用反馈（「我 → 使用反馈」）
--   成员能提交、能看自己提过的；管理员除了提交，还能看本团队所有人提的。
--   账号删掉时，TA 提的反馈随外键一起去掉
CREATE TABLE feedback (
    id          BIGINT        NOT NULL AUTO_INCREMENT,
    tenant_id   BIGINT        NOT NULL,
    member_id   BIGINT        NOT NULL,
    content     VARCHAR(1000) NOT NULL,
    created_at  DATETIME(3)   NOT NULL COMMENT '提交时间（毫秒：同一秒里提的两条也要分出先后）',
    PRIMARY KEY (id),
    KEY idx_feedback_tenant_time (tenant_id, created_at),
    CONSTRAINT fk_feedback_tenant FOREIGN KEY (tenant_id) REFERENCES tenant (id) ON DELETE CASCADE,
    CONSTRAINT fk_feedback_member FOREIGN KEY (member_id) REFERENCES member (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '使用反馈';
