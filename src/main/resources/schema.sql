-- MediVault database (MySQL 8). Run at every start; existing tables are left as they are.

CREATE TABLE IF NOT EXISTS users (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    name          VARCHAR(255) NOT NULL,
    email         VARCHAR(255) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    role          ENUM ('ADMINISTRATOR', 'DOCTOR', 'PATIENT'),
    PRIMARY KEY (id)
);

CREATE TABLE IF NOT EXISTS documents (
    id               BIGINT       NOT NULL AUTO_INCREMENT,
    owner_id         BIGINT       NOT NULL,
    title            VARCHAR(255) NOT NULL,
    category         VARCHAR(255) NOT NULL,
    filename         VARCHAR(255) NOT NULL,
    file_path        VARCHAR(255) NOT NULL,
    document_date    DATE         NOT NULL,
    upload_timestamp DATETIME(6)  NOT NULL,
    provider         VARCHAR(255),
    file_size        BIGINT,
    content_type     VARCHAR(255),
    notes            TEXT,
    PRIMARY KEY (id),
    FOREIGN KEY (owner_id) REFERENCES users (id)
);

CREATE TABLE IF NOT EXISTS document_shares (
    id           BIGINT      NOT NULL AUTO_INCREMENT,
    document_id  BIGINT      NOT NULL,
    patient_id   BIGINT      NOT NULL,
    recipient_id BIGINT      NOT NULL,
    consented_at DATETIME(6) NOT NULL,
    expires_at   DATETIME(6),
    revoked_at   DATETIME(6),
    PRIMARY KEY (id),
    FOREIGN KEY (document_id) REFERENCES documents (id),
    FOREIGN KEY (patient_id) REFERENCES users (id),
    FOREIGN KEY (recipient_id) REFERENCES users (id)
);

CREATE TABLE IF NOT EXISTS audit_logs (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    action      VARCHAR(255) NOT NULL,
    actor_id    BIGINT,
    document_id BIGINT,
    occurred_at DATETIME(6)  NOT NULL,
    details     VARCHAR(500),
    PRIMARY KEY (id),
    FOREIGN KEY (actor_id) REFERENCES users (id),
    FOREIGN KEY (document_id) REFERENCES documents (id)
);

-- Uploaded files, stored in 1 MB parts.
CREATE TABLE IF NOT EXISTS file_chunks (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    storage_name   VARCHAR(255) NOT NULL,
    position_index INT          NOT NULL,
    data           MEDIUMBLOB   NOT NULL,
    PRIMARY KEY (id),
    UNIQUE (storage_name, position_index)
);
