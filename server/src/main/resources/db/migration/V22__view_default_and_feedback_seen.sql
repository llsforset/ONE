-- V22：视图开关的逻辑反过来
--   simple_view = 1 是报销视图（只有待办和报销）。以前新账号默认是 0（能看账单），管理员按人给人开报销视图；
--   现在反过来：新账号默认是报销视图，要用账单相关功能的由管理员在「用户管理」里给 TA 打开账目视图。
--   已有的账号一个都不动（原来是什么视图，升级后还是什么视图），这里只改新账号的默认值。
--   （App 建号时会显式写这一列，所以这个默认值只是兜底；真正的默认值在 Member 这个实体类里）
ALTER TABLE `member`
    MODIFY COLUMN simple_view TINYINT(1) NOT NULL DEFAULT 1
        COMMENT '报销视图：1 = 只有待办和报销，账单功能要管理员打开（新账号默认 1）；对管理员不起作用';

-- 使用反馈的红点：每个管理员看到过的最后一条反馈是哪一条，比它新的就是没看过的。
--   按管理员账号记（同一个账号换台手机看过了，红点也都消掉），所以没有 tenant_id 列；账号删了这一行跟着删
CREATE TABLE feedback_seen (
    member_id BIGINT NOT NULL,
    seen_id   BIGINT NOT NULL DEFAULT 0 COMMENT '这个管理员看到过的最后一条反馈的 id',
    PRIMARY KEY (member_id),
    CONSTRAINT fk_feedback_seen_member FOREIGN KEY (member_id) REFERENCES member (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '使用反馈：每个管理员看到过哪一条';
