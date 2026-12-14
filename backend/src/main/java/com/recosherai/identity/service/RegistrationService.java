package com.recosherai.identity.service;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Pattern;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.recosherai.identity.api.RegisterRequest;
import com.recosherai.identity.api.UserResponse;
import com.recosherai.identity.domain.AppUser;
import com.recosherai.identity.domain.Role;
import com.recosherai.identity.persistence.UserRepository;

@Service
public class RegistrationService {

    static final int MIN_PASSWORD_LENGTH = 12;
    static final int MAX_PASSWORD_LENGTH = 64;
    static final int MAX_BCRYPT_BYTES = 72;

    private static final Pattern USERNAME =
            Pattern.compile("^[A-Za-z0-9_.-]{3,32}$");

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;

    public RegistrationService(UserRepository users, PasswordEncoder passwordEncoder) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public UserResponse register(RegisterRequest request) {
        String username = normalizeUsername(request.username());
        validatePassword(request.password());

        if (users.findByUsername(username).isPresent()) {
            throw new UsernameAlreadyUsedException();
        }

        try {
            AppUser user = users.create(
                    username, passwordEncoder.encode(request.password()), Role.USER);
            return UserResponse.from(user);
        } catch (DataIntegrityViolationException exception) {
            // A concurrent registration can win after the existence check.
            throw new UsernameAlreadyUsedException();
        }
    }

    public static String normalizeUsername(String raw) {
        String value = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if (!USERNAME.matcher(value).matches()) {
            throw new IllegalArgumentException(
                    "Username must be 3-32 characters using letters, digits, dot, dash, or underscore");
        }
        return value;
    }

    public static void validatePassword(String password) {
        if (password == null
                || password.length() < MIN_PASSWORD_LENGTH
                || password.length() > MAX_PASSWORD_LENGTH) {
            throw new IllegalArgumentException(
                    "Password must be between 12 and 64 characters");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_BCRYPT_BYTES) {
            throw new IllegalArgumentException(
                    "Password must be at most 72 UTF-8 bytes");
        }
    }
}
