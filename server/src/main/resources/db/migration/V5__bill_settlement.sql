-- V5：账单结算状态（管理员在已审核条目上切换）
ALTER TABLE `record`
    ADD COLUMN settlement ENUM('SETTLED', 'UNSETTLED') NULL COMMENT '结算状态，仅已审核账单；未结算默认';

-- 存量已审核账单默认未结算
UPDATE `record` SET settlement = 'UNSETTLED' WHERE status = 'APPROVED' AND settlement IS NULL;
