CREATE TABLE users (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    failed_login_count INT NOT NULL DEFAULT 0,
    locked_until DATETIME(6),
    password_change_required BOOLEAN NOT NULL DEFAULT FALSE,
    session_version INT NOT NULL DEFAULT 0,
    login_id    VARCHAR(50)  NOT NULL,
    password    VARCHAR(200) NOT NULL,
    name        VARCHAR(50)  NOT NULL,
    email       VARCHAR(100),
    role        VARCHAR(20)  NOT NULL,
    enabled     BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at  DATETIME(6)    NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at  DATETIME(6)    NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT uk_users_login_id UNIQUE (login_id)
);

CREATE TABLE refresh_token (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id     BIGINT       NOT NULL,
    rotated_at DATETIME(6),
    token_hash  VARCHAR(64)  NOT NULL,
    expires_at  DATETIME(6)    NOT NULL,
    created_at  DATETIME(6)    NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
    CONSTRAINT uk_refresh_token_hash UNIQUE (token_hash)
);
CREATE INDEX idx_refresh_token_user ON refresh_token (user_id);
CREATE INDEX idx_refresh_token_expires ON refresh_token (expires_at);

CREATE TABLE attachment (
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    status VARCHAR(20) NOT NULL DEFAULT 'CONFIRMED',
    original_name VARCHAR(255) NOT NULL,
    storage_key   VARCHAR(255) NOT NULL,
    content_type  VARCHAR(100),
    size_bytes    BIGINT       NOT NULL,
    created_at    DATETIME(6)    NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    created_by    VARCHAR(50)  NOT NULL,
    updated_at    DATETIME(6)    NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_by    VARCHAR(50)  NOT NULL,
    CONSTRAINT uk_attachment_storage_key UNIQUE (storage_key)
);

CREATE TABLE shedlock (
    name       VARCHAR(64)  NOT NULL PRIMARY KEY,
    lock_until DATETIME(6)    NOT NULL,
    locked_at  DATETIME(6)    NOT NULL,
    locked_by  VARCHAR(255) NOT NULL
);

CREATE TABLE notice (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    title       VARCHAR(200) NOT NULL,
    content     MEDIUMTEXT         NOT NULL,
    category    VARCHAR(20)  NOT NULL,
    pinned      BOOLEAN      NOT NULL DEFAULT FALSE,
    view_count  BIGINT       NOT NULL DEFAULT 0,
    archived    BOOLEAN      NOT NULL DEFAULT FALSE,
    archived_at DATETIME(6),
    created_at  DATETIME(6)    NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    created_by  VARCHAR(50)  NOT NULL,
    updated_at  DATETIME(6)    NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_by  VARCHAR(50)  NOT NULL
);
CREATE INDEX idx_notice_list ON notice (archived, pinned DESC, created_at DESC);
CREATE INDEX idx_notice_category ON notice (archived, category);
CREATE INDEX idx_attachment_temp_created ON attachment(status, created_at);
