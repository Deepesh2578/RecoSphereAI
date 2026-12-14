package com.recosherai.embedding.api;

import static org.hamcrest.Matchers.hasItem;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import com.recosherai.common.api.ApiExceptionHandler;
import com.recosherai.embedding.EmbeddingTestFixtures;
import com.recosherai.embedding.persistence.EmbeddingStatus;
import com.recosherai.embedding.persistence.StoredEmbedding;
import com.recosherai.embedding.service.CatalogEmbeddingService;
import com.recosherai.embedding.service.EmbeddingNotFoundException;
import com.recosherai.embedding.service.EmbeddingRunResult;
import com.recosherai.embedding.service.EmbeddingStatusSummary;

@ExtendWith(MockitoExtension.class)
class AdminEmbeddingControllerTest {

    @Mock
    private CatalogEmbeddingService embeddingService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();

        mockMvc = MockMvcBuilders
                .standaloneSetup(new AdminEmbeddingController(
                        embeddingService, EmbeddingTestFixtures.properties(8, 0)))
                .setControllerAdvice(new ApiExceptionHandler())
                .setValidator(validator)
                .build();
    }

    @Test
    void runUsesBoundedDefaultsWhenBodyIsOmitted() throws Exception {
        when(embeddingService.run(20, false, false)).thenReturn(new EmbeddingRunResult(
                "nomic-embed-text", "v1.5", 768, 3, 2, 1, 0, 25));

        mockMvc.perform(post("/api/v1/admin/embeddings/run"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.model").value("nomic-embed-text"))
                .andExpect(jsonPath("$.dimensions").value(768))
                .andExpect(jsonPath("$.candidates").value(3))
                .andExpect(jsonPath("$.embedded").value(2))
                .andExpect(jsonPath("$.skipped").value(1));
    }

    @Test
    void runPassesExplicitControls() throws Exception {
        when(embeddingService.run(5, true, true)).thenReturn(new EmbeddingRunResult(
                "nomic-embed-text", "v1.5", 768, 5, 5, 0, 0, 40));

        mockMvc.perform(post("/api/v1/admin/embeddings/run")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"limit": 5, "includeInactive": true, "force": true}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.embedded").value(5));
    }

    @Test
    void runRejectsOutOfRangeLimit() throws Exception {
        mockMvc.perform(post("/api/v1/admin/embeddings/run")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"limit": 0}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[*].field", hasItem("limit")));
    }

    @Test
    void statusReturnsEmbeddingCounts() throws Exception {
        when(embeddingService.summary()).thenReturn(new EmbeddingStatusSummary(
                "nomic-embed-text", "v1.5", 768, 10, 8, 7, 1, 2));

        mockMvc.perform(get("/api/v1/admin/embeddings/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ready").value(7))
                .andExpect(jsonPath("$.failed").value(1))
                .andExpect(jsonPath("$.missing").value(2));
    }

    @Test
    void metadataReturnsStoredIdentity() throws Exception {
        UUID id = UUID.randomUUID();
        when(embeddingService.metadata(id)).thenReturn(new StoredEmbedding(
                id, "nomic-embed-text", "v1.5", 768, "a".repeat(64),
                EmbeddingStatus.READY, null, Instant.now(), Instant.now()));

        mockMvc.perform(get("/api/v1/admin/embeddings/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.dimensions").value(768));
    }

    @Test
    void metadataNotFoundUsesStructuredError() throws Exception {
        UUID id = UUID.randomUUID();
        when(embeddingService.metadata(id)).thenThrow(
                new EmbeddingNotFoundException("No embedding exists"));

        mockMvc.perform(get("/api/v1/admin/embeddings/{id}", id))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.path").value("/api/v1/admin/embeddings/" + id));
    }
}
