-- 报销单：类目、金额、日期、材料，提交后审核，通过后待结算
ALTER TABLE `record`
    MODIFY COLUMN type ENUM('BILL', 'TODO', 'EXPENSE') NOT NULL DEFAULT 'BILL' COMMENT 'BILL=转账账单 TODO=待办 EXPENSE=报销单';

-- 管理员备注的真名。接口只在管理员请求里返回，成员之间看不到
ALTER TABLE member
    ADD COLUMN real_name VARCHAR(64) NULL COMMENT '管理员备注的真名，仅管理员可见' AFTER display_name;
