package com.medivault.backend;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.sql.init.DatabaseInitializationMode;
import org.springframework.boot.sql.init.DatabaseInitializationSettings;
import org.springframework.boot.autoconfigure.sql.init.SqlDataSourceScriptDatabaseInitializer;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.sql.ResultSet;
import java.util.List;

// Creates the tables, and moves data from the old design into them. Runs before the rest of the app.
@Component
public class DatabaseSetup extends SqlDataSourceScriptDatabaseInitializer {

    private static final Logger log = LoggerFactory.getLogger(DatabaseSetup.class);
    private static final List<String> OLD_TABLES = List.of("documents", "document_shares", "audit_logs");

    private final DataSource dataSource;
    private final JdbcTemplate jdbc;

    public DatabaseSetup(DataSource dataSource) {
        super(dataSource, settings());
        this.dataSource = dataSource;
        this.jdbc = new JdbcTemplate(dataSource);
    }

    @Override
    public boolean initializeDatabase() {
        upgradeUsers();
        boolean created = super.initializeDatabase();
        upgradeSharing();
        if (hasColumn("documents", "owner_id")) {
            copyOldData();
        }
        if (hasColumn("legacy_documents", "file_path")) {
            renameStoredFiles();
        }
        if (hasColumn("legacy_file_chunks", "storage_name")) {
            restoreOldFiles();
        }
        return created;
    }

    private static DatabaseInitializationSettings settings() {
        DatabaseInitializationSettings settings = new DatabaseInitializationSettings();
        settings.setSchemaLocations(List.of("classpath:schema.sql"));
        settings.setMode(DatabaseInitializationMode.ALWAYS);
        return settings;
    }

    // The users table keeps its rows; only its columns change. Each step is skipped once done.
    private void upgradeUsers() {
        if (hasColumn("users", "password_hash")) {
            jdbc.execute("ALTER TABLE users RENAME COLUMN password_hash TO password");
        }
        if (hasColumn("users", "id")) {
            jdbc.execute("ALTER TABLE users RENAME COLUMN id TO user_id");
        }
        if (hasColumn("users", "user_id")) {
            addColumn("users", "phone", "VARCHAR(20)");
            addColumn("users", "status", "VARCHAR(20) NOT NULL DEFAULT 'ACTIVE'");
            addColumn("users", "created_at", "DATETIME(6)");
            jdbc.update("UPDATE users SET created_at = CURRENT_TIMESTAMP WHERE created_at IS NULL");
            jdbc.update("UPDATE users SET role = 'PATIENT' WHERE role IS NULL");
        }
    }

    // Added for the Doctor Portal. Shares made before it allowed downloading, so they keep that.
    private void upgradeSharing() {
        if (!hasColumn("sharingpermissions", "revoked_at")) {
            addColumn("sharingpermissions", "revoked_at", "DATETIME(6)");
            jdbc.update("UPDATE sharingpermissions SET permission_type = 'DOWNLOAD'");
        }
        jdbc.update("UPDATE doctors SET status = 'APPROVED' WHERE status = 'PENDING'");
        try {
            jdbc.execute("CREATE UNIQUE INDEX ux_doctors_registration ON doctors (registration_number)");
        } catch (DataAccessException alreadyThere) {
            log.debug("Registration numbers are already unique.");
        }
    }

    private void addColumn(String table, String name, String type) {
        if (!hasColumn(table, name)) {
            jdbc.execute("ALTER TABLE " + table + " ADD COLUMN " + name + " " + type);
        }
    }

    // All rows are copied or none. The old tables are then kept, renamed, as a backup.
    private void copyOldData() {
        log.info("Moving data into the new tables.");
        new TransactionTemplate(new DataSourceTransactionManager(dataSource)).executeWithoutResult(status ->
                new ResourceDatabasePopulator(new ClassPathResource("migrate-data.sql")).execute(dataSource));
        for (String table : OLD_TABLES) {
            if (hasColumn(table, "id")) {
                jdbc.execute("ALTER TABLE " + table + " RENAME TO legacy_" + table);
            }
        }
        log.info("Data moved. The old tables are kept with the prefix legacy_.");
    }

    // Puts back the files of an earlier upgrade that moved them out of the file table.
    private void restoreOldFiles() {
        jdbc.update("INSERT INTO file_chunks (storage_name, position_index, data) "
                + "SELECT h.document_url, c.position_index, c.data FROM legacy_file_chunks c "
                + "JOIN legacy_documents d ON d.file_path = c.storage_name "
                + "JOIN healthrecords h ON h.record_id = d.id "
                + "WHERE NOT EXISTS (SELECT 1 FROM file_chunks n "
                + "WHERE n.storage_name = h.document_url AND n.position_index = c.position_index)");
    }

    // A few old files get a new ending during the upgrade; the stored parts follow the new name.
    private void renameStoredFiles() {
        jdbc.query("SELECT d.file_path, h.document_url FROM legacy_documents d "
                + "JOIN healthrecords h ON h.record_id = d.id WHERE d.file_path <> h.document_url",
                (ResultSet row) -> {
                    jdbc.update("UPDATE file_chunks SET storage_name = ? WHERE storage_name = ?",
                            row.getString(2), row.getString(1));
                });
    }

    private boolean hasColumn(String table, String column) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.columns "
                + "WHERE LOWER(table_schema) = LOWER(SCHEMA()) AND LOWER(table_name) = ? "
                + "AND LOWER(column_name) = ?", Integer.class, table, column);
        return count != null && count > 0;
    }
}
