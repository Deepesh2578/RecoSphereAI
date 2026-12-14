package com.recosherai.recommendation.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import com.recosherai.common.api.ApiExceptionHandler;
import com.recosherai.recommendation.service.RecommendationService;
import com.recosherai.recommendation.service.RecommendationUnavailableException;

class RecommendationControllerTest {

    private static final UUID ITEM = UUID.fromString(
            "20000000-0000-4000-8000-000000000009");

    private RecommendationService service;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        service = mock(RecommendationService.class);
        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();

        mockMvc = MockMvcBuilders
                .standaloneSetup(new RecommendationController(service))
                .setControllerAdvice(new ApiExceptionHandler())
                .setValidator(validator)
                .build();
    }

    @Test
    void similarEndpointAppliesBoundedParameters() throws Exception {
        when(service.similar(ITEM, "games", 5, true)).thenReturn(response("similar"));

        mockMvc.perform(get("/api/v1/recommendations/similar/{id}", ITEM)
                        .param("category", "games")
                        .param("limit", "5")
                        .param("diversity", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.strategy").value("similar"))
                .andExpect(jsonPath("$.personalized").value(false))
                .andExpect(jsonPath("$.content").isArray());
    }

    @Test
    void preferenceEndpointAcceptsExplicitRequestScopedPreferences() throws Exception {
        when(service.recommend(any())).thenReturn(response("preferences"));

        mockMvc.perform(post("/api/v1/recommendations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "categoryPreferences": ["games"],
                                  "positiveItemIds": ["20000000-0000-4000-8000-000000000009"],
                                  "negativeItemIds": [],
                                  "textPreference": "coastal puzzle",
                                  "limit": 5,
                                  "diversity": false
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.strategy").value("preferences"));

        verify(service).recommend(any(RecommendationRequest.class));
    }

    @Test
    void emptyPostBodyIsAcceptedAsDiscovery() throws Exception {
        when(service.recommend(null)).thenReturn(response("discovery"));

        mockMvc.perform(post("/api/v1/recommendations")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.strategy").value("discovery"));
    }

    @Test
    void discoverEndpointIsAvailable() throws Exception {
        when(service.discovery(eq("games"), eq(3), eq(null), eq(false), any()))
                .thenReturn(response("discovery"));

        mockMvc.perform(get("/api/v1/recommendations/discover")
                        .param("category", "games")
                        .param("limit", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.strategy").value("discovery"));
    }

    @Test
    void malformedItemIdUsesTheSharedErrorEnvelope() throws Exception {
        mockMvc.perform(get("/api/v1/recommendations/similar/not-a-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void oversizedPreferenceListsAreRejected() throws Exception {
        String ids = String.join(",", java.util.Collections.nCopies(
                11, "\"20000000-0000-4000-8000-000000000009\""));

        mockMvc.perform(post("/api/v1/recommendations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"positiveItemIds\":[" + ids + "]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Validation failed"));
    }

    @Test
    void dependencyFailuresMapToStructured503() throws Exception {
        when(service.similar(ITEM, null, null, null)).thenThrow(
                new RecommendationUnavailableException(
                        "Text preference embedding failed"));

        mockMvc.perform(get("/api/v1/recommendations/similar/{id}", ITEM))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.message").value(
                        "Recommendations are temporarily unavailable"));
    }

    private static RecommendationResponse response(String strategy) {
        return new RecommendationResponse(
                strategy,
                "preferences".equals(strategy),
                false,
                null,
                new RecommendationApplied(
                        null, List.of(), List.of(), List.of(), null, null, false, 0),
                List.of(),
                10,
                0,
                false,
                "none");
    }
}
