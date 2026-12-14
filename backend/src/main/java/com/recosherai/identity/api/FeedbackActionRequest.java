package com.recosherai.identity.api;

import java.util.UUID;

import com.recosherai.identity.domain.FeedbackAction;

import jakarta.validation.constraints.NotNull;

public record FeedbackActionRequest(
        @NotNull UUID itemId,
        @NotNull FeedbackAction action) {
}
