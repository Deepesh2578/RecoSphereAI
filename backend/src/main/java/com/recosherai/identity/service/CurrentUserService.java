package com.recosherai.identity.service;

import java.util.UUID;

import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import com.recosherai.identity.security.AppUserPrincipal;

/**
 * Resolves the caller from the security context. No API accepts a user id from
 * the client for authorization decisions.
 */
@Service
public class CurrentUserService {

    public AppUserPrincipal requirePrincipal() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null
                && authentication.isAuthenticated()
                && authentication.getPrincipal() instanceof AppUserPrincipal principal) {
            return principal;
        }
        throw new AuthenticationCredentialsNotFoundException("Authentication required");
    }

    public UUID requireUserId() {
        return requirePrincipal().id();
    }
}
