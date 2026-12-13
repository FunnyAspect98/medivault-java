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

    @Column(nullable = false)
    private String status = "APPROVED";

    protected Doctor() {
    }

    public Doctor(User user) {
        this.user = user;
    }

    public User getUser() { return user; }
    public void setStatus(String status) {
        this.status = status;
    }
}
