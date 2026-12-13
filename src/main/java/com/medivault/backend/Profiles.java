package com.medivault.backend;

import com.medivault.backend.model.Doctor;
import com.medivault.backend.model.Patient;
import com.medivault.backend.model.User;
import com.medivault.backend.repository.DoctorRepository;
import com.medivault.backend.repository.PatientRepository;
import org.springframework.stereotype.Component;

// Finds a user's row in the patients or doctors table, creating it the first time.
@Component
public class Profiles {

    private final PatientRepository patients;
    private final DoctorRepository doctors;

    public Profiles(PatientRepository patients, DoctorRepository doctors) {
        this.patients = patients;
        this.doctors = doctors;
    }

    public Patient patient(User user) {
        return patients.findByUserId(user.getId()).orElseGet(() -> patients.save(new Patient(user)));
    }

    public Doctor doctor(User user) {
        return doctors.findByUserId(user.getId()).orElseGet(() -> doctors.save(new Doctor(user)));
    }

    // Keeps the doctors table in step when an administrator changes a role.
    public void setDoctor(User user, boolean approved) {
        if (approved || doctors.findByUserId(user.getId()).isPresent()) {
            Doctor doctor = doctor(user);
            doctor.setStatus(approved ? "APPROVED" : "INACTIVE");
            doctors.save(doctor);
        }
    }
}
