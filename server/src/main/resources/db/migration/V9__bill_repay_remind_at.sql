-- 还款提醒时间：为空 = 到还款时间再提醒；管理员审批、直接添加或修改账目时可以单独提前设一个提醒时间
ALTER TABLE record
    ADD COLUMN repay_remind_at DATETIME NULL COMMENT '还款提醒时间（空=还款时间到点提醒）';
