package com.medivault.backend.model;

import jakarta.persistence.*;

@Entity
@Table(name = "doctors")
public class Doctor {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "doctor_id")
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, unique = true)
    private User user;

    // Copied from users, so this table can be read on its own.
    private String name;
    private String email;
    private String phone;

    private String specialization;
    private String qualification;

    @Column(name = "registration_number", unique = true)
    private String registrationNumber;

    private String hospital;
    private Integer experience;

    // APPROVED, or INACTIVE once an administrator takes the doctor role away.
    @Column(nullable = false)
    private String status = "APPROVED";

    protected Doctor() {
    }

    public Doctor(User user) {
        this.user = user;
        copyContact(user);
    }

    public void copyContact(User user) {
        this.name = user.getName();
        this.email = user.getEmail();
        this.phone = user.getPhone();
    }

    public void register(String registrationNumber) {
        this.registrationNumber = registrationNumber;
    }

    // Only for accounts that have none; it cannot be changed afterwards.
    public void addRegistrationNumber(String number) {
        if (registrationNumber == null) {
            registrationNumber = number;
        }
    }

    public void updateProfile(String specialization, String qualification, String hospital, Integer experience) {
        this.specialization = specialization;
        this.qualification = qualification;
        this.hospital = hospital;
        this.experience = experience;
    }

    public Long getId() { return id; }
    public User getUser() { return user; }
    public String getSpecialization() { return specialization; }
    public String getQualification() { return qualification; }
    public String getRegistrationNumber() { return registrationNumber; }
    public String getHospital() { return hospital; }
    public Integer getExperience() { return experience; }
    public String getStatus() { return status; }

    public void setStatus(String status) {
        this.status = status;
    }
}
