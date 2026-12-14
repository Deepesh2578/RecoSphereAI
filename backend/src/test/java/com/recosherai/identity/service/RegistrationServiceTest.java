package com.recosherai.identity.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.recosherai.identity.api.RegisterRequest;
import com.recosherai.identity.api.UserResponse;
import com.recosherai.identity.domain.AppUser;
import com.recosherai.identity.domain.Role;
import com.recosherai.identity.persistence.UserRepository;

class RegistrationServiceTest {

    private final UserRepository users = Mockito.mock(UserRepository.class);
    private final PasswordEncoder encoder = Mockito.mock(PasswordEncoder.class);
    private final RegistrationService service = new RegistrationService(users, encoder);

    @Test
    void registersANormalizedUserWithAHashedPassword() {
        when(users.findByUsername("alice")).thenReturn(Optional.empty());
        when(encoder.encode("correct horse battery staple")).thenReturn("bcrypt-hash");
        when(users.create(eq("alice"), eq("bcrypt-hash"), eq(Role.USER)))
                .thenReturn(new AppUser(
                        UUID.randomUUID(), "alice", "bcrypt-hash", Role.USER, true,
                        Instant.now()));

        UserResponse response = service.register(
                new RegisterRequest("  Alice  ", "correct horse battery staple"));

        assertThat(response.username()).isEqualTo("alice");
        assertThat(response.role()).isEqualTo("USER");
        verify(users).create("alice", "bcrypt-hash", Role.USER);
    }

    @Test
    void rejectsDuplicateUsernamesCaseInsensitively() {
        when(users.findByUsername("alice")).thenReturn(Optional.of(
                new AppUser(UUID.randomUUID(), "alice", "hash", Role.USER, true, Instant.now())));

        assertThatThrownBy(() -> service.register(
                new RegisterRequest("ALICE", "correct horse battery staple")))
                .isInstanceOf(UsernameAlreadyUsedException.class);
    }

    @Test
    void mapsAConcurrentUniqueViolationToAConflict() {
        when(users.findByUsername("alice")).thenReturn(Optional.empty());
        when(encoder.encode(any())).thenReturn("hash");
        when(users.create(any(), any(), any()))
                .thenThrow(new DataIntegrityViolationException("duplicate"));

        assertThatThrownBy(() -> service.register(
                new RegisterRequest("alice", "correct horse battery staple")))
                .isInstanceOf(UsernameAlreadyUsedException.class);
    }

    @Test
    void rejectsInvalidUsernameAndPasswordShapes() {
        assertThatThrownBy(() -> RegistrationService.normalizeUsername("ab"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RegistrationService.normalizeUsername("has space"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RegistrationService.validatePassword("short"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RegistrationService.validatePassword("x".repeat(65)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RegistrationService.validatePassword("é".repeat(40)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void neverAcceptsAClientSuppliedRole() {
        when(users.findByUsername("bob")).thenReturn(Optional.empty());
        when(encoder.encode(any())).thenReturn("hash");
        when(users.create(any(), any(), any())).thenAnswer(invocation -> new AppUser(
                UUID.randomUUID(),
                invocation.getArgument(0),
                invocation.getArgument(1),
                invocation.getArgument(2),
                true,
                Instant.now()));

        UserResponse response = service.register(
                new RegisterRequest("bob", "correct horse battery staple"));

        assertThat(response.role()).isEqualTo("USER");
        verify(users).create("bob", "hash", Role.USER);
    }
}
