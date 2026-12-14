package com.recosherai.identity.security;

import java.io.IOException;
import java.time.Instant;
import java.util.List;

import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import com.recosherai.common.api.ApiError;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes the shared error envelope from servlet filters, where MVC exception
 * handlers do not run.
 */
@Component
public class SecurityErrorWriter {

    private final JsonMapper jsonMapper;

    public SecurityErrorWriter(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    public void write(
            HttpServletRequest request,
            HttpServletResponse response,
            int status,
            String message) throws IOException {
        response.setStatus(status);
        response.setCharacterEncoding("UTF-8");
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        ApiError body = new ApiError(
                Instant.now(),
                status,
                status == 401 ? "Unauthorized"
                        : status == 403 ? "Forbidden"
                        : status == 429 ? "Too Many Requests"
                        : "Error",
                message,
                request.getRequestURI(),
                List.of());
        response.getWriter().write(jsonMapper.writeValueAsString(body));
    }
}
