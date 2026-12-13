package com.medivault.backend;

import com.medivault.backend.model.Document;
import com.medivault.backend.model.DocumentShare;
import com.medivault.backend.model.User;
import com.medivault.backend.repository.DocumentShareRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

// The one place where access is granted and taken away, so the history stays in step.
@Service
public class SharingService {

    private final DocumentShareRepository shares;
    private final Profiles profiles;
    private final AuditTrail audit;

    public SharingService(DocumentShareRepository shares, Profiles profiles, AuditTrail audit) {
        this.shares = shares;
        this.profiles = profiles;
        this.audit = audit;
    }

    // The records must belong to the patient, and the other account must be a doctor. Callers check both.
    @Transactional
    public void grant(User patient, List<Document> records, User doctor, String permissionType, Instant expiry) {
        for (Document record : records) {
            // Sharing again replaces the earlier permission, which stays in the history.
            shares.findAllByDocumentIdAndDoctorUserId(record.getId(), doctor.getId()).forEach(DocumentShare::revoke);
            shares.save(new DocumentShare(record, profiles.patient(patient), profiles.doctor(doctor),
                    permissionType, expiry));
            audit.record(patient, "SHARE_GRANTED", "healthrecords", record.getId(), doctor.getId());
        }
    }

    @Transactional
    public void revoke(DocumentShare share) {
        share.revoke();
        shares.save(share);
        User patient = share.getPatient();
        audit.record(patient, "SHARE_REVOKED", "healthrecords", share.getDocument().getId(),
                share.getRecipient().getId());
    }
}
