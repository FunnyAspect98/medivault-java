-- One-time copy from the old tables into the diagram's tables. Run by DatabaseSetup.
-- Every insert skips rows that are already there, so it is safe to run again.

INSERT INTO patients (user_id)
SELECT u.user_id FROM users u
WHERE NOT EXISTS (SELECT 1 FROM patients p WHERE p.user_id = u.user_id);

INSERT INTO doctors (user_id, status)
SELECT u.user_id, CASE WHEN u.role = 'DOCTOR' THEN 'APPROVED' ELSE 'INACTIVE' END FROM users u
WHERE (u.role = 'DOCTOR' OR u.user_id IN (SELECT recipient_id FROM document_shares))
  AND NOT EXISTS (SELECT 1 FROM doctors x WHERE x.user_id = u.user_id);

-- The hospital or doctor text has no column of its own, so it is kept at the end of the description.
-- created_at holds the date of the record; updated_at keeps the upload time.
INSERT INTO healthrecords (record_id, patient_id, record_type, title, description, document_url, created_at, updated_at)
SELECT d.id, p.patient_id, d.category, d.title,
       CASE WHEN d.provider IS NULL OR d.provider = '' THEN d.notes
            WHEN d.notes IS NULL OR d.notes = '' THEN CONCAT('Hospital or doctor: ', d.provider)
            ELSE CONCAT(d.notes, CHAR(10), 'Hospital or doctor: ', d.provider) END,
       CASE WHEN d.content_type = 'application/pdf' AND LOWER(d.file_path) NOT LIKE '%.pdf' THEN CONCAT(d.file_path, '.pdf')
            WHEN d.content_type = 'image/png' AND LOWER(d.file_path) NOT LIKE '%.png' THEN CONCAT(d.file_path, '.png')
            WHEN d.content_type = 'image/jpeg' AND LOWER(d.file_path) NOT LIKE '%.jpg'
                 AND LOWER(d.file_path) NOT LIKE '%.jpeg' THEN CONCAT(d.file_path, '.jpg')
            ELSE d.file_path END,
       CAST(CONCAT(d.document_date, ' 12:00:00') AS DATETIME(6)),
       d.upload_timestamp
FROM documents d
JOIN patients p ON p.user_id = d.owner_id
WHERE NOT EXISTS (SELECT 1 FROM healthrecords h WHERE h.record_id = d.id);

INSERT INTO sharingpermissions (permission_id, patient_id, doctor_id, record_id, permission_type, status, granted_at, expires_at)
SELECT s.id, p.patient_id, x.doctor_id, s.document_id, 'DOWNLOAD',
       CASE WHEN s.revoked_at IS NULL THEN 'ACTIVE' ELSE 'REVOKED' END, s.consented_at, s.expires_at
FROM document_shares s
JOIN patients p ON p.user_id = s.patient_id
JOIN doctors x ON x.user_id = s.recipient_id
WHERE NOT EXISTS (SELECT 1 FROM sharingpermissions n WHERE n.permission_id = s.id);

-- Entries with no user cannot be stored in the new design; they stay in the backup table.
INSERT INTO auditlogs (log_id, user_id, action, resource, resource_id, target_user_id, timestamp)
SELECT a.id, a.actor_id, a.action,
       CASE WHEN a.action = 'ROLE_CHANGED' THEN 'users' ELSE 'healthrecords' END,
       a.document_id,
       CASE WHEN d.owner_id <> a.actor_id THEN d.owner_id END,
       a.occurred_at
FROM audit_logs a
LEFT JOIN documents d ON d.id = a.document_id
WHERE a.actor_id IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM auditlogs n WHERE n.log_id = a.id);
