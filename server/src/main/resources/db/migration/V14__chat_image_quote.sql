-- V14：聊天支持发图片和引用
--   msg_type：TEXT 文字 / IMAGE 图片。图片的文件路径和像素宽高（客户端先按宽高留好位置，图到了不跳动）
--   quote_*：引用的是哪一条（id），以及当时的快照（发送人名字、文字摘要或「[图片]」）。
--            聊天记录 3 个月会清理，原消息没了之后引用还看得懂，所以存快照而不是每次去查
ALTER TABLE `message`
    ADD COLUMN msg_type   VARCHAR(16)  NOT NULL DEFAULT 'TEXT' COMMENT 'TEXT 文字 / IMAGE 图片' AFTER content,
    ADD COLUMN image_path VARCHAR(255) DEFAULT NULL COMMENT '图片消息的文件（相对上传根目录）' AFTER msg_type,
    ADD COLUMN image_w    INT          DEFAULT NULL COMMENT '图片像素宽' AFTER image_path,
    ADD COLUMN image_h    INT          DEFAULT NULL COMMENT '图片像素高' AFTER image_w,
    ADD COLUMN quote_id   BIGINT       DEFAULT NULL COMMENT '引用的那条消息 id（被清理后可能已经不在了）' AFTER image_h,
    ADD COLUMN quote_name VARCHAR(64)  DEFAULT NULL COMMENT '引用快照：发送人名字' AFTER quote_id,
    ADD COLUMN quote_text VARCHAR(200) DEFAULT NULL COMMENT '引用快照：文字摘要或「[图片]」' AFTER quote_name;
