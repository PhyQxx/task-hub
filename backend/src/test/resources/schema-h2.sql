-- 测试专用 H2（MODE=MySQL）schema：由 spring.sql.init 在集成测试启动时执行。
-- 与 QA 推导的生产表结构同源（backend/NOTES.md §3），仅覆盖权限测试涉及的表。
CREATE TABLE IF NOT EXISTS members (
    id               BIGINT AUTO_INCREMENT PRIMARY KEY,
    member_id        VARCHAR(64)  NULL,
    nickname         VARCHAR(64)  NULL,
    role             VARCHAR(32)  NULL,
    skills           VARCHAR(255) NULL,
    weekly_capacity  FLOAT        NULL,
    is_active        INT          NULL,
    phone            VARCHAR(32)  NULL,
    password         VARCHAR(128) NULL,
    avatar           VARCHAR(255) NULL,
    email            VARCHAR(128) NULL,
    created_at       TIMESTAMP    NULL,
    updated_at       TIMESTAMP    NULL,
    CONSTRAINT uk_members_member_id UNIQUE (member_id),
    CONSTRAINT uk_members_phone UNIQUE (phone)
);

CREATE TABLE IF NOT EXISTS projects (
    id           BIGINT AUTO_INCREMENT PRIMARY KEY,
    project_id   VARCHAR(64)  NULL,
    name         VARCHAR(128) NULL,
    description  VARCHAR(512) NULL,
    owner_id     VARCHAR(64)  NULL,
    start_date   DATE         NULL,
    end_date     DATE         NULL,
    status       VARCHAR(32)  NULL,
    created_at   TIMESTAMP    NULL,
    updated_at   TIMESTAMP    NULL,
    CONSTRAINT uk_projects_project_id UNIQUE (project_id)
);

CREATE TABLE IF NOT EXISTS project_members (
    id         BIGINT AUTO_INCREMENT PRIMARY KEY,
    project_id VARCHAR(64) NULL,
    member_id  VARCHAR(64) NULL,
    role       VARCHAR(32) NULL,
    joined_at  TIMESTAMP   NULL
);

CREATE TABLE IF NOT EXISTS tasks (
    id             BIGINT AUTO_INCREMENT PRIMARY KEY,
    task_id        VARCHAR(64)  NULL,
    title          VARCHAR(255) NULL,
    description    TEXT         NULL,
    project_id     VARCHAR(64)  NULL,
    assignee_id    VARCHAR(64)  NULL,
    start_date     DATE         NULL,
    end_date       DATE         NULL,
    duration       INT          NULL,
    estimated_hours FLOAT       NULL,
    actual_hours   FLOAT        NULL,
    progress       INT          NULL,
    status         VARCHAR(32)  NULL,
    priority       VARCHAR(32)  NULL,
    blocked_reason VARCHAR(512) NULL,
    blocked_at     TIMESTAMP    NULL,
    is_milestone   INT          NULL,
    milestone_date DATE         NULL,
    tags           VARCHAR(512) NULL,
    created_by     VARCHAR(64)  NULL,
    created_at     TIMESTAMP    NULL,
    updated_at     TIMESTAMP    NULL,
    CONSTRAINT uk_tasks_task_id UNIQUE (task_id)
);

CREATE TABLE IF NOT EXISTS task_dependencies (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    task_id         VARCHAR(64) NULL,
    depends_on      VARCHAR(64) NULL,
    dependency_type VARCHAR(16) NULL,
    created_at      TIMESTAMP   NULL
);

CREATE TABLE IF NOT EXISTS task_work_logs (
    id             BIGINT AUTO_INCREMENT PRIMARY KEY,
    log_id         VARCHAR(64)  NULL,
    task_id        VARCHAR(64)  NULL,
    user_id        VARCHAR(64)  NULL,
    log_date       DATE         NULL,
    today_done     VARCHAR(1024) NULL,
    tomorrow_plan  VARCHAR(1024) NULL,
    current_status VARCHAR(64)  NULL,
    blocked_reason VARCHAR(512) NULL,
    hours_spent    FLOAT        NULL,
    created_at     TIMESTAMP    NULL,
    updated_at     TIMESTAMP    NULL,
    CONSTRAINT uk_task_work_logs_task_date UNIQUE (task_id, log_date)
);

CREATE TABLE IF NOT EXISTS task_history (
    id         BIGINT AUTO_INCREMENT PRIMARY KEY,
    task_id    VARCHAR(64)   NULL,
    operator   VARCHAR(64)   NULL,
    action     VARCHAR(64)   NULL,
    detail     VARCHAR(2048) NULL,
    created_at TIMESTAMP     NULL
);

CREATE TABLE IF NOT EXISTS task_comments (
    id         BIGINT AUTO_INCREMENT PRIMARY KEY,
    comment_id VARCHAR(64)   NULL,
    task_id    VARCHAR(64)   NULL,
    user_id    VARCHAR(128)  NULL,
    content    VARCHAR(2048) NULL,
    created_at TIMESTAMP     NULL,
    updated_at TIMESTAMP     NULL,
    CONSTRAINT uk_task_comments_comment_id UNIQUE (comment_id)
);
