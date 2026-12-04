package com.ledgerlock.repository;

import com.ledgerlock.domain.entity.Role;
import com.ledgerlock.domain.enums.UserRole;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface RoleRepository extends JpaRepository<Role, Short> {

    Optional<Role> findByName(UserRole name);
}
