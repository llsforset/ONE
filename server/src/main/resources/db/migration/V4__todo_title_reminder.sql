-- V4：待办名称 + 计划时间点二次提醒
ALTER TABLE `record`
    ADD COLUMN title VARCHAR(120) NULL COMMENT '待办名称（TODO 用）' AFTER type,
    ADD COLUMN reminded_at_occur TINYINT(1) NOT NULL DEFAULT 0 COMMENT '计划时间点的提醒是否已发送';

-- 存量待办：标题用原 remark 内容补齐
UPDATE `record` SET title = remark WHERE type = 'TODO' AND title IS NULL AND remark IS NOT NULL;
