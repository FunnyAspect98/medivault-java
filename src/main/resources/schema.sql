-- MediVault database (MySQL 8), following the entity-relationship diagram.
-- Run at every start; existing tables are left as they are.

CREATE TABLE IF NOT EXISTS users (
    user_id    BIGINT       NOT NULL AUTO_INCREMENT,
    name       VARCHAR(255) NOT NULL,
    email      VARCHAR(255) NOT NULL UNIQUE,
    password   VARCHAR(255) NOT NULL, -- BCrypt hash, never the password itself
    role       VARCHAR(20)  NOT NULL,
    phone      VARCHAR(20),
    status     VARCHAR(20)  NOT NULL,
    created_at DATETIME(6)  NOT NULL,
    PRIMARY KEY (user_id)
);

CREATE TABLE IF NOT EXISTS patients (
    patient_id                 BIGINT NOT NULL AUTO_INCREMENT,
    user_id                    BIGINT NOT NULL UNIQUE,
    date_of_birth              DATE,
    gender                     VARCHAR(20),
    blood_group                VARCHAR(5),
    address                    VARCHAR(500),
    emergency_contact_name     VARCHAR(255),
    emergency_contact_phone    VARCHAR(20),
    emergency_contact_relation VARCHAR(50),
    allergies                  TEXT,
    medical_history            TEXT,
    PRIMARY KEY (patient_id),
    FOREIGN KEY (user_id) REFERENCES users (user_id)
);

CREATE TABLE IF NOT EXISTS doctors (
    doctor_id           BIGINT NOT NULL AUTO_INCREMENT,
    user_id             BIGINT NOT NULL UNIQUE,
    specialization      VARCHAR(100),
    qualification       VARCHAR(100),
    registration_number VARCHAR(100),
    hospital            VARCHAR(200),
    experience          INT,
    status              VARCHAR(20) NOT NULL,
    PRIMARY KEY (doctor_id),
    FOREIGN KEY (user_id) REFERENCES users (user_id)
);

CREATE TABLE IF NOT EXISTS healthrecords (
    record_id     BIGINT       NOT NULL AUTO_INCREMENT,
    patient_id    BIGINT       NOT NULL,
    doctor_id     BIGINT,
    record_type   VARCHAR(255) NOT NULL,
    title         VARCHAR(255) NOT NULL,
    description   TEXT,
    diagnosis     TEXT,
    medications   TEXT,
    lab_results   TEXT,
    document_url  VARCHAR(255) NOT NULL, -- name of the file in the storage folder
    created_at    DATETIME(6)  NOT NULL,
    updated_at    DATETIME(6)  NOT NULL,
    PRIMARY KEY (record_id),
    FOREIGN KEY (patient_id) REFERENCES patients (patient_id),
    FOREIGN KEY (doctor_id) REFERENCES doctors (doctor_id)
);

CREATE TABLE IF NOT EXISTS sharingpermissions (
    permission_id   BIGINT      NOT NULL AUTO_INCREMENT,
    patient_id      BIGINT      NOT NULL,
    doctor_id       BIGINT      NOT NULL,
    record_id       BIGINT      NOT NULL,
    permission_type VARCHAR(20) NOT NULL,
    status          VARCHAR(20) NOT NULL,
    granted_at      DATETIME(6) NOT NULL,
    expires_at      DATETIME(6),
    revoked_at      DATETIME(6),
    PRIMARY KEY (permission_id),
    FOREIGN KEY (patient_id) REFERENCES patients (patient_id),
    FOREIGN KEY (doctor_id) REFERENCES doctors (doctor_id),
    FOREIGN KEY (record_id) REFERENCES healthrecords (record_id)
);

CREATE TABLE IF NOT EXISTS auditlogs (
    log_id         BIGINT       NOT NULL AUTO_INCREMENT,
    user_id        BIGINT       NOT NULL,
    action         VARCHAR(255) NOT NULL,
    resource       VARCHAR(50),
    resource_id    BIGINT, -- no foreign key, so the history survives a deleted record
    target_user_id BIGINT,
    ip_address     VARCHAR(45),
    timestamp      DATETIME(6)  NOT NULL,
    PRIMARY KEY (log_id),
    FOREIGN KEY (user_id) REFERENCES users (user_id),
    FOREIGN KEY (target_user_id) REFERENCES users (user_id)
);

-- Messages shown to doctors about sharing.
CREATE TABLE IF NOT EXISTS notifications (
    notification_id BIGINT       NOT NULL AUTO_INCREMENT,
    user_id         BIGINT       NOT NULL,
    kind            VARCHAR(20)  NOT NULL,
    message         VARCHAR(500) NOT NULL,
    permission_id   BIGINT,
    is_read         BOOLEAN      NOT NULL,
    created_at      DATETIME(6)  NOT NULL,
    PRIMARY KEY (notification_id),
    FOREIGN KEY (user_id) REFERENCES users (user_id)
);

-- Contents of the uploaded files, in 1 MB parts. Storage only, so it is not part of the diagram.
CREATE TABLE IF NOT EXISTS file_chunks (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    storage_name   VARCHAR(255) NOT NULL,
    position_index INT          NOT NULL,
    data           MEDIUMBLOB   NOT NULL,
    PRIMARY KEY (id),
    UNIQUE (storage_name, position_index)
);
