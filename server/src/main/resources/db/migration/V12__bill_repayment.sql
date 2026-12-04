-- V12：账单还款状态。结算状态挂在转账日条目上，还款状态挂在还款日条目上，两个相互独立
ALTER TABLE `record`
    ADD COLUMN repayment ENUM('REPAID', 'UNPAID') NULL COMMENT '还款状态，仅已审核账单；对方把钱还了没有' AFTER settlement;

-- 以前「已结」的含义就是钱已经还了：存量的已结算账单当作已还款；其余已审核账单默认未还款
UPDATE `record` SET repayment = 'REPAID' WHERE settlement = 'SETTLED';
UPDATE `record` SET repayment = 'UNPAID' WHERE type = 'BILL' AND status = 'APPROVED' AND repayment IS NULL;
