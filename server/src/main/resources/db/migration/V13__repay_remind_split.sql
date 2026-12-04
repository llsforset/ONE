-- V13：账单还款提醒拆成两条，各记各的：到还款时间提醒一次，单独设了提醒时间的到那个时间也提醒一次。
-- 以前只有一个标记、按 COALESCE(repay_remind_at, repay_at) 触发，单独设过提醒的账单到还款时间就不再提醒了
ALTER TABLE `record`
    ADD COLUMN reminded_repay_custom TINYINT(1) NOT NULL DEFAULT 0 COMMENT '单独设置的还款提醒是否已发送' AFTER reminded_repay;

CREATE INDEX idx_record_repay_custom ON record (reminded_repay_custom, repay_remind_at);

-- 存量的 reminded_repay = 1 是「当时生效的那个时间点已经提醒过」。单独设过提醒、还款时间还没到的，发的是单独设的那次：
-- 到还款时间还要再提醒一次；还款时间已经过去的，两次都算发过（不补发）
UPDATE `record` SET reminded_repay_custom = 1,
    reminded_repay = IF(repay_at <= NOW(), 1, 0)
WHERE repay_remind_at IS NOT NULL AND reminded_repay = 1;
