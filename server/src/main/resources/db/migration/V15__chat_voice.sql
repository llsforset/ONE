-- V15：聊天支持发语音
--   msg_type 多一种 VOICE。语音文件放在 image_path 里，和图片共用同一套上传、鉴权取文件、过期清理；
--   audio_sec 是这条语音有多少秒（气泡上显示多长）
ALTER TABLE `message`
    MODIFY COLUMN msg_type   VARCHAR(16)  NOT NULL DEFAULT 'TEXT' COMMENT 'TEXT 文字 / IMAGE 图片 / VOICE 语音' AFTER content,
    MODIFY COLUMN image_path VARCHAR(255) DEFAULT NULL COMMENT '图片 / 语音消息的文件（相对上传根目录）' AFTER msg_type,
    ADD COLUMN audio_sec INT DEFAULT NULL COMMENT '语音消息的时长（秒）' AFTER quote_text;
