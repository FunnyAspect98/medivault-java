package com.medivault.backend;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Map;

// Turns stored values into readable text. Pages use it as @fmt.
@Component("fmt")
public class DisplayFormat {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", Locale.ENGLISH);
    private static final List<String> CATEGORIES = List.of("Prescriptions", "Lab Reports", "Medical Certificates",
            "Discharge Summaries", "Scan and Imaging Reports", "Vaccination Records", "Other Documents");
    private static final Map<String, String> ACTIONS = Map.ofEntries(
            Map.entry("DOCUMENT_UPLOADED", "Uploaded"), Map.entry("DOCUMENT_DOWNLOADED", "Opened or downloaded"),
            Map.entry("DOCUMENT_DELETED", "Deleted"), Map.entry("SHARE_GRANTED", "Access granted"),
            Map.entry("SHARE_REVOKED", "Access revoked"), Map.entry("SHARE_VIEWED", "Shared file opened"),
            Map.entry("SHARE_DOWNLOADED", "Shared file downloaded"), Map.entry("ROLE_CHANGED", "Role changed"),
            Map.entry("DOCTOR_REGISTERED", "Doctor registered"), Map.entry("DOCTOR_LOGIN", "Doctor signed in"),
            Map.entry("DOCTOR_PROFILE_UPDATED", "Profile updated"),
            Map.entry("PATIENT_PROFILE_UPDATED", "Profile updated"));

    private final ZoneId zone;
    private final FileStorageService files;

    public DisplayFormat(@Value("${medivault.time-zone:Asia/Kolkata}") String zone,
                         FileStorageService files) {
        this.zone = ZoneId.of(zone);
        this.files = files;
    }

    public List<String> categories() { return CATEGORIES; }

    public LocalDate today() { return LocalDate.now(zone); }

    // Default end of a new share, in the form a date and time box expects.
    public String nextWeek() {
        return LocalDateTime.now(zone).plusDays(7).truncatedTo(ChronoUnit.MINUTES).toString();
    }

    // Reads the value of a date and time box.
    public Instant instant(String localDateTime) {
        return LocalDateTime.parse(localDateTime).atZone(zone).toInstant();
    }

    public String date(LocalDate value) { return DATE.format(value); }

    public String day(Instant value) { return DATE.format(value.atZone(zone)); }

    public String time(Instant value) { return TIME.format(value.atZone(zone)); }

    public String size(String storedName) {
        long value = files.size(storedName);
        return value >= 1024 * 1024
                ? String.format(Locale.ROOT, "%.1f MB", value / 1048576.0)
                : Math.max(1, Math.round(value / 1024.0)) + " KB";
    }

    public String type(String contentType) {
        return contentType.substring(contentType.indexOf('/') + 1).toUpperCase(Locale.ROOT);
    }

    public String action(String action) { return ACTIONS.getOrDefault(action, action); }

    public String role(Object role) {
        String name = role.toString();
        return name.charAt(0) + name.substring(1).toLowerCase(Locale.ROOT);
    }
}
