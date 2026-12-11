-- V18：用户 ID 保护名单（管理员在设置里配置，普通用户看不到这个功能）
--   名单里的用户 ID 只能被名单里的其他用户主动发起会话；名单外的人来添加时，
--   服务端的回答和「这个 ID 不存在」完全一样。已经建立的会话不受影响
ALTER TABLE `member`
    ADD COLUMN id_protected TINYINT(1) NOT NULL DEFAULT 0 COMMENT '在用户 ID 保护名单里：只有名单里的用户能主动和 TA 建立会话' AFTER simple_view;
