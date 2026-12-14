package com.recosherai.identity.service;

import java.util.UUID;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.recosherai.identity.domain.AppUser;
import com.recosherai.identity.persistence.UserRepository;

@Service
public class AccountService {

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;

    public AccountService(UserRepository users, PasswordEncoder passwordEncoder) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
    }

    /**
     * Deletes only the account and its cascaded preferences/feedback. Catalog
     * items and shared embeddings are not touched.
     */
    @Transactional
    public void delete(UUID userId, String currentPassword) {
        AppUser user = users.findById(userId)
                .orElseThrow(() -> new IllegalStateException("Authenticated user no longer exists"));
        if (currentPassword == null
                || !passwordEncoder.matches(currentPassword, user.passwordHash())) {
            throw new InvalidPasswordException();
        }
        users.deleteById(userId);
    }
}
