package com.medivault.backend;

import com.medivault.backend.model.Document;
import com.medivault.backend.model.DocumentShare;
import com.medivault.backend.model.Notification;
import com.medivault.backend.model.User;
import com.medivault.backend.repository.DocumentShareRepository;
import com.medivault.backend.repository.NotificationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

// The one place where access is granted and taken away, so history and messages stay in step.
@Service
public class SharingService {

    private static final Duration EXPIRY_WARNING = Duration.ofDays(3);

    private final DocumentShareRepository shares;
    private final NotificationRepository notifications;
    private final Profiles profiles;
    private final AuditTrail audit;

    public SharingService(DocumentShareRepository shares, NotificationRepository notifications,
                          Profiles profiles, AuditTrail audit) {
        this.shares = shares;
        this.notifications = notifications;
        this.profiles = profiles;
        this.audit = audit;
    }

    // The records must belong to the patient, and the doctor must be approved. Callers check both.
    @Transactional
    public void grant(User patient, List<Document> records, User doctor, String permissionType, Instant expiry) {
        for (Document record : records) {
            // Sharing again replaces the earlier permission, which stays in the history.
            shares.findAllByDocumentIdAndDoctorUserId(record.getId(), doctor.getId()).forEach(DocumentShare::revoke);
            shares.save(new DocumentShare(record, profiles.patient(patient), profiles.doctor(doctor),
                    permissionType, expiry));
            audit.record(patient, "SHARE_GRANTED", "healthrecords", record.getId(), doctor.getId());
        }
        String what = records.size() == 1 ? "\"" + records.getFirst().getTitle() + "\"" : records.size() + " records";
        notify(doctor, "GRANTED", patient.getName() + " shared " + what + " with you.", null);
    }

    @Transactional
    public void revoke(DocumentShare share) {
        share.revoke();
        shares.save(share);
        User patient = share.getPatient();
        audit.record(patient, "SHARE_REVOKED", "healthrecords", share.getDocument().getId(),
                share.getRecipient().getId());
        notify(share.getRecipient(), "REVOKED",
                patient.getName() + " removed your access to \"" + share.getDocument().getTitle() + "\".", share.getId());
    }

    // Warns a doctor once about each share that ends within three days.
    @Transactional
    public void warnAboutExpiry(List<DocumentShare> activeShares) {
        Instant soon = Instant.now().plus(EXPIRY_WARNING);
        for (DocumentShare share : activeShares) {
            boolean endsSoon = share.getExpiresAt() != null && share.getExpiresAt().isBefore(soon);
            if (endsSoon && !notifications.existsByPermissionIdAndKind(share.getId(), "EXPIRING")) {
                notify(share.getRecipient(), "EXPIRING",
                        "Your access to \"" + share.getDocument().getTitle() + "\" ends soon.", share.getId());
            }
        }
    }

    private void notify(User user, String kind, String message, Long permissionId) {
        String text = message.length() > 500 ? message.substring(0, 500) : message;
        notifications.save(new Notification(user.getId(), kind, text, permissionId));
    }
}
