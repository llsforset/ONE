-- ONE 记账 V1 初始表结构
-- 多租户策略：共享库 + 全业务表 tenant_id 行级隔离（应用层租户插件强制注入）

CREATE TABLE tenant (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    name        VARCHAR(64)  NOT NULL COMMENT '租户名称',
    join_code   CHAR(8)      NOT NULL COMMENT '加入码，新成员凭此加入租户',
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_tenant_join_code (join_code)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '租户';

CREATE TABLE member (
    id              BIGINT      NOT NULL AUTO_INCREMENT,
    tenant_id       BIGINT      NOT NULL,
    username        VARCHAR(32) NOT NULL COMMENT '登录名，全局唯一',
    password_hash   VARCHAR(72) NOT NULL COMMENT 'BCrypt 哈希',
    display_name    VARCHAR(64) NOT NULL,
    role            ENUM('ADMIN', 'MEMBER') NOT NULL DEFAULT 'MEMBER',
    failed_attempts INT         NOT NULL DEFAULT 0 COMMENT '连续登录失败次数',
    locked_until    DATETIME    NULL COMMENT '爆破锁定截止时间',
    created_at      DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_member_username (username),
    KEY idx_member_tenant (tenant_id),
    CONSTRAINT fk_member_tenant FOREIGN KEY (tenant_id) REFERENCES tenant (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '租户成员';

CREATE TABLE person (
    id         BIGINT      NOT NULL AUTO_INCREMENT,
    tenant_id  BIGINT      NOT NULL,
    name       VARCHAR(64) NOT NULL COMMENT '人物预设名',
    created_by BIGINT      NOT NULL,
    created_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_person_tenant_name (tenant_id, name),
    CONSTRAINT fk_person_tenant FOREIGN KEY (tenant_id) REFERENCES tenant (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '人物预设（下拉框数据源）';

CREATE TABLE channel (
    id         BIGINT      NOT NULL AUTO_INCREMENT,
    tenant_id  BIGINT      NOT NULL,
    name       VARCHAR(64) NOT NULL COMMENT '渠道预设名（支付宝/微信/银行卡…）',
    created_by BIGINT      NOT NULL,
    created_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_channel_tenant_name (tenant_id, name),
    CONSTRAINT fk_channel_tenant FOREIGN KEY (tenant_id) REFERENCES tenant (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '渠道预设（下拉框数据源）';

CREATE TABLE `record` (
    id         BIGINT        NOT NULL AUTO_INCREMENT,
    tenant_id  BIGINT        NOT NULL,
    member_id  BIGINT        NOT NULL COMMENT '记录人',
    person_id  BIGINT        NOT NULL COMMENT '对方人物',
    channel_id BIGINT        NOT NULL COMMENT '转账渠道',
    direction  ENUM('IN', 'OUT') NOT NULL DEFAULT 'OUT' COMMENT 'IN=收 OUT=支',
    amount     DECIMAL(12, 2) NOT NULL COMMENT '金额，两位小数',
    occur_at   DATETIME      NOT NULL COMMENT '发生/计划时间',
    remind_at  DATETIME      NULL COMMENT '提醒时间（未来账用，默认=occur_at）',
    reminded   TINYINT(1)    NOT NULL DEFAULT 0 COMMENT '是否已推送过提醒',
    remark     VARCHAR(255)  NULL,
    created_at DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_record_tenant_occur (tenant_id, occur_at),
    KEY idx_record_remind (reminded, remind_at),
    CONSTRAINT fk_record_tenant FOREIGN KEY (tenant_id) REFERENCES tenant (id) ON DELETE CASCADE,
    CONSTRAINT fk_record_person FOREIGN KEY (person_id) REFERENCES person (id),
    CONSTRAINT fk_record_channel FOREIGN KEY (channel_id) REFERENCES channel (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '账目';

CREATE TABLE retention_config (
    id         BIGINT   NOT NULL AUTO_INCREMENT,
    tenant_id  BIGINT   NOT NULL,
    months     INT      NOT NULL DEFAULT 3 COMMENT '保留月数，超期硬删除',
    updated_by BIGINT   NOT NULL,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_retention_tenant (tenant_id),
    CONSTRAINT chk_retention_months CHECK (months IN (1, 3, 6, 12))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '账目保留期配置（管理员可改）';

CREATE TABLE refresh_token (
    id         BIGINT   NOT NULL AUTO_INCREMENT,
    member_id  BIGINT   NOT NULL,
    token_hash CHAR(64) NOT NULL COMMENT 'token 的 SHA-256，不存原文',
    expires_at DATETIME NOT NULL,
    revoked    TINYINT(1) NOT NULL DEFAULT 0,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_refresh_hash (token_hash),
    KEY idx_refresh_member (member_id),
    CONSTRAINT fk_refresh_member FOREIGN KEY (member_id) REFERENCES member (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '刷新令牌（旋转更新，可吊销）';
