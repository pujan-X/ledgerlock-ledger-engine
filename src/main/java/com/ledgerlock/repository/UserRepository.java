package com.ledgerlock.repository;

import com.ledgerlock.domain.entity.User;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, UUID> {

    Optional<User> findByEmailIgnoreCase(String email);

    boolean existsByEmailIgnoreCase(String email);

    @Query("""
            SELECT u.id FROM User u
            JOIN u.roles r
            WHERE r.name = com.ledgerlock.domain.enums.UserRole.ADMIN
            ORDER BY u.createdAt ASC
            """)
    List<UUID> findAdminUserIds(Pageable pageable);
}
