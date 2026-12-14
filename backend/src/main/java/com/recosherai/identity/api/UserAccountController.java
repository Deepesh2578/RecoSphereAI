package com.recosherai.identity.api;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.recosherai.identity.service.AccountService;
import com.recosherai.identity.service.CurrentUserService;
import com.recosherai.identity.service.FeedbackService;
import com.recosherai.identity.service.PersonalizedRecommendationService;
import com.recosherai.identity.service.PreferenceService;
import com.recosherai.recommendation.api.RecommendationResponse;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;

@RestController
@RequestMapping("/api/v1/users/me")
@Validated
public class UserAccountController {

    private final CurrentUserService currentUser;
    private final PreferenceService preferences;
    private final FeedbackService feedback;
    private final PersonalizedRecommendationService personalizedRecommendations;
    private final AccountService accounts;

    public UserAccountController(
            CurrentUserService currentUser,
            PreferenceService preferences,
            FeedbackService feedback,
            PersonalizedRecommendationService personalizedRecommendations,
            AccountService accounts) {
        this.currentUser = currentUser;
        this.preferences = preferences;
        this.feedback = feedback;
        this.personalizedRecommendations = personalizedRecommendations;
        this.accounts = accounts;
    }

    @GetMapping("/preferences")
    public PreferencesResponse preferences() {
        return preferences.get(currentUser.requireUserId());
    }

    @PutMapping("/preferences")
    public PreferencesResponse updatePreferences(
            @Valid @RequestBody UpdatePreferencesRequest request) {
        return preferences.update(currentUser.requireUserId(), request);
    }

    @DeleteMapping("/preferences")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clearPreferences() {
        preferences.clear(currentUser.requireUserId());
    }

    @GetMapping("/feedback")
    public List<FeedbackResponse> feedback() {
        return feedback.list(currentUser.requireUserId());
    }

    @PostMapping("/feedback")
    public ResponseEntity<FeedbackResponse> applyFeedback(
            @Valid @RequestBody FeedbackActionRequest request) {
        return feedback.apply(currentUser.requireUserId(), request)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @DeleteMapping("/feedback/{itemId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeFeedback(@PathVariable UUID itemId) {
        feedback.remove(currentUser.requireUserId(), itemId);
    }

    @GetMapping("/recommendations")
    public RecommendationResponse recommendations(
            @RequestParam(required = false) String category,
            @RequestParam(required = false) @Min(1) Integer limit,
            @RequestParam(required = false) Boolean diversity) {
        return personalizedRecommendations.recommend(
                currentUser.requireUserId(), category, limit, diversity);
    }

    /**
     * Immediate, transactional account deletion. Owned preferences and feedback
     * cascade; catalog records and shared embeddings are untouched.
     */
    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteAccount(
            @Valid @RequestBody AccountDeletionRequest request,
            HttpServletRequest servletRequest) {
        accounts.delete(currentUser.requireUserId(), request.password());
        var session = servletRequest.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        SecurityContextHolder.clearContext();
    }
}
