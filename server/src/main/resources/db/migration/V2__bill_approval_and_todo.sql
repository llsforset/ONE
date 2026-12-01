-- V2：账单审批流 + TODO 类型 + 截图凭证 + 人物可见性

ALTER TABLE `record`
    ADD COLUMN type ENUM('BILL', 'TODO') NOT NULL DEFAULT 'BILL' COMMENT 'BILL=转账账单 TODO=待办(永久保存)',
    ADD COLUMN status ENUM('PENDING', 'APPROVED', 'REJECTED') NULL COMMENT '审批状态，仅 BILL 有；TODO 为空',
    ADD COLUMN approved_by BIGINT NULL COMMENT '审批人',
    ADD COLUMN approved_at DATETIME NULL COMMENT '审批时间',
    ADD COLUMN reject_reason VARCHAR(255) NULL COMMENT '驳回原因',
    ADD COLUMN image_path VARCHAR(255) NULL COMMENT '转账截图存储路径（相对上传根目录）',
    ADD COLUMN image_mime VARCHAR(64) NULL,
    MODIFY COLUMN occur_at DATETIME NULL COMMENT '发生/计划时间（PENDING 审批中为空，审批时由管理员补）',
    ADD INDEX idx_record_status (status, created_at);

ALTER TABLE person
    ADD COLUMN visible_all TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否全租户可见（0=仅指定成员可见，防联系人名单泄漏）';

CREATE TABLE person_visibility (
    id         BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id  BIGINT NOT NULL,
    person_id  BIGINT NOT NULL,
    member_id  BIGINT NOT NULL COMMENT '可见此人物的成员',
    PRIMARY KEY (id),
    UNIQUE KEY uk_pv_person_member (person_id, member_id),
    KEY idx_pv_member (member_id),
    CONSTRAINT fk_pv_person FOREIGN KEY (person_id) REFERENCES person (id) ON DELETE CASCADE,
    CONSTRAINT fk_pv_tenant FOREIGN KEY (tenant_id) REFERENCES tenant (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '人物可见性分配';
