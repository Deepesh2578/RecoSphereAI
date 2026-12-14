package com.recosherai.identity.security;

import java.io.IOException;

import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.stereotype.Component;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Component
public class JsonAuthenticationFailureHandler implements AuthenticationFailureHandler {

    private final SecurityErrorWriter errorWriter;

    public JsonAuthenticationFailureHandler(SecurityErrorWriter errorWriter) {
        this.errorWriter = errorWriter;
    }

    @Override
    public void onAuthenticationFailure(
            HttpServletRequest request,
            HttpServletResponse response,
            AuthenticationException exception) throws IOException, ServletException {
        // Deliberately generic: never reveal whether the username exists.
        errorWriter.write(request, response, 401, "Invalid username or password");
    }
}
