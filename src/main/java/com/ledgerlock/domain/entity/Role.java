package com.ledgerlock.domain.entity;

import com.ledgerlock.domain.enums.UserRole;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "roles")
public class Role {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Short id;

    @Enumerated(EnumType.STRING)
    @Column(name = "name", nullable = false, unique = true, length = 32)
    private UserRole name;

    protected Role() {
    }

    public Role(UserRole name) {
        this.name = name;
    }

    public Short getId() {
        return id;
    }

    public UserRole getName() {
        return name;
    }
}
