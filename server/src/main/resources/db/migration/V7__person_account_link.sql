-- 人物与账号一一对应：账单提交 / 管理员直接添加时，人物自动取关联账号的昵称。
-- member_id 为空表示管理员手工建的预设。
ALTER TABLE person
    ADD COLUMN member_id BIGINT NULL COMMENT '对应的账号（member.id）';

-- 一个账号只对应一条人物记录
CREATE UNIQUE INDEX uk_person_member ON person (member_id);
