-- 배포 DB 스키마. 빈 데이터베이스에 한 번만 적용한다. 기준은 docs/erd.md다.
-- compose.prod.yaml의 MySQL은 데이터 볼륨이 비어 있는 첫 시작에 이 파일을 자동으로 실행한다.
-- 이후의 변경은 이 파일을 고치는 것과 별도로 ALTER SQL 파일로 남긴다. (백업과 확인 뒤 적용)
-- enum은 VARCHAR이며, 값의 확인은 애플리케이션이 한다.

CREATE TABLE users (
    id                BIGINT       NOT NULL AUTO_INCREMENT,
    email             VARCHAR(254) NOT NULL,
    google_sub        VARCHAR(255) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    storage_agreed_at DATETIME(6)  NOT NULL,
    ai_agreed_at      DATETIME(6),
    notify_days       INT          NOT NULL,
    created_at        DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_users_email UNIQUE (email),
    CONSTRAINT uk_users_google_sub UNIQUE (google_sub)
);

CREATE TABLE category (
    id            BIGINT      NOT NULL AUTO_INCREMENT,
    user_id       BIGINT      NOT NULL,
    name          VARCHAR(30) NOT NULL,
    alert_enabled BIT(1)      NOT NULL,
    favorite      BIT(1)      NOT NULL,
    created_at    DATETIME(6) NOT NULL,
    icon          VARCHAR(20),
    PRIMARY KEY (id),
    CONSTRAINT uk_category_user_name UNIQUE (user_id, name),
    CONSTRAINT fk_category_user FOREIGN KEY (user_id) REFERENCES users (id)
);

CREATE TABLE screenshot (
    id                    BIGINT       NOT NULL AUTO_INCREMENT,
    user_id               BIGINT       NOT NULL,
    category_id           BIGINT,
    file_path             VARCHAR(255) NOT NULL,
    content_type          VARCHAR(50)  NOT NULL,
    file_hash             VARCHAR(64)  NOT NULL,
    status                VARCHAR(20)  NOT NULL,
    later                 BIT(1)       NOT NULL,
    title                 VARCHAR(200),
    extracted_text        TEXT,
    memo                  VARCHAR(1000),
    taken_on              DATE         NOT NULL,
    uploaded_at           DATETIME(6)  NOT NULL,
    organized_at          DATETIME(6),
    expiry_status         VARCHAR(20)  NOT NULL,
    expiry_date           DATE,
    used_at               DATETIME(6),
    retry_count           INT          NOT NULL,
    analysis_request_id   VARCHAR(36),
    analysis_requested_at DATETIME(6),
    version               BIGINT       NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_screenshot_file_path UNIQUE (file_path),
    CONSTRAINT uk_screenshot_user_hash UNIQUE (user_id, file_hash),
    INDEX idx_screenshot_user_status_later (user_id, status, later),
    INDEX idx_screenshot_user_category (user_id, category_id),
    INDEX idx_screenshot_expiry (expiry_status, expiry_date),
    CONSTRAINT fk_screenshot_user FOREIGN KEY (user_id) REFERENCES users (id),
    -- 카테고리를 지울 때 서비스가 먼저 스크린샷을 옮긴다. 빠뜨리면 삭제가 실패한다.
    CONSTRAINT fk_screenshot_category FOREIGN KEY (category_id) REFERENCES category (id)
);

CREATE TABLE draft (
    screenshot_id BIGINT      NOT NULL,
    category_id   BIGINT,
    title         VARCHAR(200),
    memo          VARCHAR(1000),
    tags          VARCHAR(500),
    expiry_choice VARCHAR(20),
    expiry_date   DATE,
    action        VARCHAR(20) NOT NULL,
    updated_at    DATETIME(6) NOT NULL,
    PRIMARY KEY (screenshot_id),
    CONSTRAINT fk_draft_screenshot FOREIGN KEY (screenshot_id) REFERENCES screenshot (id),
    CONSTRAINT fk_draft_category FOREIGN KEY (category_id) REFERENCES category (id) ON DELETE SET NULL
);

CREATE TABLE analysis_result (
    screenshot_id  BIGINT      NOT NULL,
    category_id    BIGINT,
    title          VARCHAR(200),
    tags           VARCHAR(500),
    expiry_date    DATE,
    evidence       VARCHAR(1000),
    failure_reason VARCHAR(20),
    applied_at     DATETIME(6),
    created_at     DATETIME(6) NOT NULL,
    PRIMARY KEY (screenshot_id),
    CONSTRAINT fk_analysis_result_screenshot FOREIGN KEY (screenshot_id) REFERENCES screenshot (id),
    CONSTRAINT fk_analysis_result_category FOREIGN KEY (category_id) REFERENCES category (id) ON DELETE SET NULL
);

CREATE TABLE tag (
    id      BIGINT      NOT NULL AUTO_INCREMENT,
    user_id BIGINT      NOT NULL,
    name    VARCHAR(15) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_tag_user_name UNIQUE (user_id, name),
    CONSTRAINT fk_tag_user FOREIGN KEY (user_id) REFERENCES users (id)
);

CREATE TABLE screenshot_tag (
    screenshot_id BIGINT NOT NULL,
    tag_id        BIGINT NOT NULL,
    PRIMARY KEY (screenshot_id, tag_id),
    CONSTRAINT fk_screenshot_tag_screenshot FOREIGN KEY (screenshot_id) REFERENCES screenshot (id),
    CONSTRAINT fk_screenshot_tag_tag FOREIGN KEY (tag_id) REFERENCES tag (id)
);

CREATE TABLE link (
    id          BIGINT        NOT NULL AUTO_INCREMENT,
    user_id     BIGINT        NOT NULL,
    category_id BIGINT,
    url         VARCHAR(2048) NOT NULL,
    title       VARCHAR(300),
    description VARCHAR(1000),
    created_at  DATETIME(6)   NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_link_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_link_category FOREIGN KEY (category_id) REFERENCES category (id) ON DELETE SET NULL
);

CREATE TABLE push_subscription (
    id            BIGINT        NOT NULL AUTO_INCREMENT,
    user_id       BIGINT        NOT NULL,
    endpoint      VARCHAR(2048) NOT NULL,
    endpoint_hash VARCHAR(64)   NOT NULL,
    p256dh        VARCHAR(200)  NOT NULL,
    auth          VARCHAR(100)  NOT NULL,
    created_at    DATETIME(6)   NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_push_subscription_endpoint UNIQUE (endpoint_hash),
    CONSTRAINT fk_push_subscription_user FOREIGN KEY (user_id) REFERENCES users (id)
);

CREATE TABLE notification_log (
    id                 BIGINT      NOT NULL AUTO_INCREMENT,
    screenshot_id      BIGINT      NOT NULL,
    target_expiry_date DATE        NOT NULL,
    status             VARCHAR(20) NOT NULL,
    attempt_count      INT         NOT NULL,
    last_attempted_at  DATETIME(6),
    sent_at            DATETIME(6),
    PRIMARY KEY (id),
    CONSTRAINT uk_notification_log_expiry UNIQUE (screenshot_id, target_expiry_date),
    CONSTRAINT fk_notification_log_screenshot FOREIGN KEY (screenshot_id) REFERENCES screenshot (id)
);

-- 자동 로그인 토큰 (Spring Security 형식)
CREATE TABLE persistent_logins (
    series    VARCHAR(64)  NOT NULL,
    username  VARCHAR(254) NOT NULL,
    token     VARCHAR(64)  NOT NULL,
    last_used TIMESTAMP    NOT NULL,
    PRIMARY KEY (series),
    INDEX idx_persistent_logins_username (username)
);
