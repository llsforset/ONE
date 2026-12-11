-- V23：内置推送的开关，按账号记
--   消息通知默认走阿里云推送（App 的进程不在了也能由手机系统弹出来）。App 的「我 → 通知与推送」里可以打开
--   内置的长连接推送当备用：打开了服务器给这个账号推送时只走长连接，不再走阿里云。
--   默认 0（关着）；老版本的 App 不认识这个设置，也一直是 0，服务器照旧给它们走长连接
ALTER TABLE `member`
    ADD COLUMN push_sse TINYINT(1) NOT NULL DEFAULT 0
        COMMENT '内置的长连接推送开着：1 = 这个账号的推送只走长连接，不走阿里云'
        AFTER simple_view;
