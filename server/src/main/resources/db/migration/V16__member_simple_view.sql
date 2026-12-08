-- V16：简洁视图（管理员在「用户管理」里按人指定）
--   开了之后这个账号只用聊天、待办和设置：App 隐去记账、审核相关的部分，服务端对账目 / 审核的接口也一律拒绝
ALTER TABLE `member`
    ADD COLUMN simple_view TINYINT(1) NOT NULL DEFAULT 0 COMMENT '简洁视图：只用聊天和待办，账目 / 审核功能对它关闭' AFTER role;
