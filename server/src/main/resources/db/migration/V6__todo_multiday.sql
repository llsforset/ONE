-- V6：待办支持跨日期（连成一片，苹果日历式）
ALTER TABLE `record`
    ADD COLUMN end_at DATETIME NULL COMMENT '待办结束时间（跨天时与 occur_at 连成一片）';
