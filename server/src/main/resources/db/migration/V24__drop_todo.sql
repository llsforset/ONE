-- V24：待办功能下线（2026-12-14）
--   接口、App 里的界面都已经去掉。这里把存量的待办删掉，再收掉只有待办在用的东西：
--   type 里的 TODO、跨天结束时间、重复规则、按次完成的记录、待办的补充说明。
--   先删数据再改列：改完之后 type 里已经没有 TODO，留着行的话 ALTER 会失败。
--   title（报销事由）、remark（早期账单的备注）、转账 / 还款提醒那些列账单和报销单还在用，不动
DELETE FROM `record` WHERE type = 'TODO';

ALTER TABLE `record`
    MODIFY COLUMN type ENUM('BILL', 'EXPENSE') NOT NULL DEFAULT 'BILL' COMMENT 'BILL=转账账单 EXPENSE=报销单',
    MODIFY COLUMN title VARCHAR(120) NULL COMMENT '报销事由（EXPENSE 用；账单为空）',
    MODIFY COLUMN status ENUM('PENDING', 'APPROVED', 'REJECTED') NULL COMMENT '审批状态',
    DROP COLUMN end_at,
    DROP COLUMN repeat_rule,
    DROP COLUMN done_dates,
    DROP COLUMN note;
