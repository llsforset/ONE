-- 账单的还款时间：由管理员在审批或直接添加时填写；日历上转账日与还款日各显示一个事件
ALTER TABLE record
    ADD COLUMN repay_at DATETIME NULL COMMENT '账单还款时间（管理员填写）',
    ADD COLUMN reminded_repay TINYINT(1) NOT NULL DEFAULT 0 COMMENT '还款时间点的提醒是否已发送',
    ADD COLUMN note VARCHAR(255) NULL COMMENT '备注（待办的补充说明）';

CREATE INDEX idx_record_repay ON record (reminded_repay, repay_at);
