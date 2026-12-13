package com.medivault.backend;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.sql.init.DatabaseInitializationMode;
import org.springframework.boot.sql.init.DatabaseInitializationSettings;
import org.springframework.boot.autoconfigure.sql.init.SqlDataSourceScriptDatabaseInitializer;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.io.ByteArrayOutputStream;
import java.sql.ResultSet;
import java.util.List;

// Creates the tables, and moves data from the old design into them. Runs before the rest of the app.
@Component
public class DatabaseSetup extends SqlDataSourceScriptDatabaseInitializer {

    private static final Logger log = LoggerFactory.getLogger(DatabaseSetup.class);
    private static final List<String> OLD_TABLES = List.of("documents", "document_shares", "audit_logs", "file_chunks");

    private final DataSource dataSource;
    private final JdbcTemplate jdbc;
    private final FileStorageService files;

    public DatabaseSetup(DataSource dataSource, FileStorageService files) {
        super(dataSource, settings());
        this.dataSource = dataSource;
        this.jdbc = new JdbcTemplate(dataSource);
        this.files = files;
    }

    @Override
    public boolean initializeDatabase() {
        upgradeUsers();
        boolean created = super.initializeDatabase();
        if (hasColumn("documents", "owner_id")) {
            copyOldData();
        }
        if (hasColumn("legacy_documents", "file_path")) {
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
            addColumn("phone", "VARCHAR(20)");
            addColumn("status", "VARCHAR(20) NOT NULL DEFAULT 'ACTIVE'");
            addColumn("created_at", "DATETIME(6)");
            jdbc.update("UPDATE users SET created_at = CURRENT_TIMESTAMP WHERE created_at IS NULL");
            jdbc.update("UPDATE users SET role = 'PATIENT' WHERE role IS NULL");
        }
    }

    private void addColumn(String name, String type) {
        if (!hasColumn("users", name)) {
            jdbc.execute("ALTER TABLE users ADD COLUMN " + name + " " + type);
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

    // Puts each old file in the storage folder under its new name, if it is not there yet.
    private void restoreOldFiles() {
        boolean inDatabase = hasColumn("legacy_file_chunks", "storage_name"); // older versions used only the folder
        jdbc.query("SELECT d.file_path, h.document_url FROM legacy_documents d "
                + "JOIN healthrecords h ON h.record_id = d.id", (ResultSet row) -> {
            String oldName = row.getString(1);
            String newName = row.getString(2);
            if (files.read(newName) != null) {
                return;
            }
            ByteArrayOutputStream data = new ByteArrayOutputStream();
            if (inDatabase) jdbc.query("SELECT data FROM legacy_file_chunks WHERE storage_name = ? ORDER BY position_index",
                    (ResultSet chunk) -> data.writeBytes(chunk.getBytes(1)), oldName);
            byte[] content = data.size() > 0 ? data.toByteArray() : files.read(oldName);
            if (content != null) {
                files.save(newName, content);
            }
        });
    }

    private boolean hasColumn(String table, String column) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.columns "
                + "WHERE LOWER(table_schema) = LOWER(SCHEMA()) AND LOWER(table_name) = ? "
                + "AND LOWER(column_name) = ?", Integer.class, table, column);
        return count != null && count > 0;
    }
}
