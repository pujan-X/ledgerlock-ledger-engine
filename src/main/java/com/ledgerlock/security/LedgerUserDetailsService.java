package com.ledgerlock.security;

import com.ledgerlock.domain.entity.User;
import com.ledgerlock.repository.UserRepository;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

@Service
public class LedgerUserDetailsService implements UserDetailsService {

    private final UserRepository userRepository;

    public LedgerUserDetailsService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    public UserDetails loadUserByUsername(String email) throws UsernameNotFoundException {
        User user = userRepository.findByEmailIgnoreCase(email.trim())
                .orElseThrow(() -> new UsernameNotFoundException("User not found: " + email));
        return LedgerUserPrincipal.fromUser(user);
    }
}
