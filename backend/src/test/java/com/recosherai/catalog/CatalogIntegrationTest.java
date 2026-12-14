package com.recosherai.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItems;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import com.jayway.jsonpath.JsonPath;
import com.recosherai.catalog.api.AdminCatalogController;
import com.recosherai.catalog.api.CatalogController;
import com.recosherai.common.api.ApiExceptionHandler;

@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@Transactional
class CatalogIntegrationTest {

    private static final String CATEGORY_SLUG = "integration-category";
    private static final UUID CATEGORY_ID =
            UUID.fromString("aaaaaaaa-0000-4000-8000-000000000001");

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:1.0.0-pg17"))
            .withDatabaseName("recosphere_test")
            .withUsername("recosphere")
            .withPassword("test-password");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        // Tests use schema migrations only; demo seed data is excluded.
        registry.add("spring.flyway.locations", () -> "classpath:db/migration");
    }

    @Autowired
    private CatalogController catalogController;

    @Autowired
    private AdminCatalogController adminCatalogController;

    @Autowired
    private JdbcTemplate jdbc;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();

        // Phase 7 protects the admin API with method security. This test covers
        // catalog CRUD, so it runs with an ADMIN principal; the HTTP-level
        // authorization tests live in IdentitySecurityIntegrationTest.
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        "catalog-test-admin", null,
                        List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));

        mockMvc = MockMvcBuilders
                .standaloneSetup(catalogController, adminCatalogController)
                .setControllerAdvice(new ApiExceptionHandler())
                .setValidator(validator)
                .build();

        jdbc.update("""
                INSERT INTO categories (id, slug, name, description)
                VALUES (?, ?, 'Integration Category', 'Category used by tests')
                ON CONFLICT (slug) DO NOTHING
                """, CATEGORY_ID, CATEGORY_SLUG);
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void flywayAppliesSchemaAndEnablesPgvector() {
        String extensionVersion = jdbc.queryForObject(
                "SELECT extversion FROM pg_extension WHERE extname = 'vector'",
                String.class);
        assertThat(extensionVersion).isNotBlank();

        assertThat(jdbc.queryForObject(
                "SELECT to_regclass('public.catalog_items')::text", String.class))
                .isEqualTo("catalog_items");

        Integer applied = jdbc.queryForObject(
                "SELECT count(*) FROM flyway_schema_history WHERE success", Integer.class);
        assertThat(applied).isGreaterThanOrEqualTo(3);

        // Demo seed location is excluded in tests.
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM catalog_items", Integer.class)).isZero();
    }

    @Test
    void createReadUpdateAndSoftDelete() throws Exception {
        String createBody = """
                {
                  "title": "  Integration Item  ",
                  "description": "  Created by an integration test  ",
                  "categoryId": "%s",
                  "releaseYear": 2024,
                  "tags": ["Sci-Fi", " drama ", "sci-fi"]
                }
                """.formatted(CATEGORY_ID);

        MvcResult created = mockMvc.perform(post("/api/v1/admin/catalog")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.title").value("Integration Item"))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.tags", hasItems("drama", "sci-fi")))
                .andReturn();

        String id = JsonPath.read(
                created.getResponse().getContentAsString(StandardCharsets.UTF_8), "$.id");

        mockMvc.perform(get("/api/v1/catalog/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.description").value("Created by an integration test"));

        String updateBody = """
                {
                  "title": "Integration Item Updated",
                  "description": "Updated",
                  "categoryId": "%s",
                  "releaseYear": 2025,
                  "active": false,
                  "tags": ["updated"]
                }
                """.formatted(CATEGORY_ID);

        mockMvc.perform(put("/api/v1/admin/catalog/{id}", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Integration Item Updated"))
                .andExpect(jsonPath("$.active").value(false));

        mockMvc.perform(delete("/api/v1/admin/catalog/{id}", id))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/catalog/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));
    }

    @Test
    void listSupportsPaginationSortingAndFilters() throws Exception {
        insertItem("11111111-0000-4000-8000-000000000001", "Alpha One", 2001, true);
        insertItem("11111111-0000-4000-8000-000000000002", "Beta Two", 2002, true);
        insertItem("11111111-0000-4000-8000-000000000003", "Gamma Three", 2003, true);
        insertItem("11111111-0000-4000-8000-000000000004", "Delta Four", 2004, true);
        insertItem("11111111-0000-4000-8000-000000000005", "Epsilon Five", 2005, false);
        insertTag("11111111-0000-4000-8000-000000000001", "shared");
        insertTag("11111111-0000-4000-8000-000000000002", "shared");

        mockMvc.perform(get("/api/v1/catalog")
                        .param("category", CATEGORY_SLUG)
                        .param("page", "0")
                        .param("size", "2")
                        .param("sort", "title,asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(5))
                .andExpect(jsonPath("$.totalPages").value(3))
                .andExpect(jsonPath("$.content[0].title").value("Alpha One"))
                .andExpect(jsonPath("$.content[1].title").value("Beta Two"));

        mockMvc.perform(get("/api/v1/catalog")
                        .param("category", CATEGORY_SLUG)
                        .param("tag", "shared"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));

        mockMvc.perform(get("/api/v1/catalog")
                        .param("category", CATEGORY_SLUG)
                        .param("active", "false"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].title").value("Epsilon Five"));

        mockMvc.perform(get("/api/v1/catalog")
                        .param("category", CATEGORY_SLUG)
                        .param("q", "gamma"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void validationAndErrorResponsesAreConsistent() throws Exception {
        mockMvc.perform(post("/api/v1/admin/catalog")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title": " ", "categoryId": null}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.fieldErrors[*].field", hasItems("title", "categoryId")))
                .andExpect(jsonPath("$.path").value("/api/v1/admin/catalog"));

        mockMvc.perform(get("/api/v1/catalog/{id}", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("Not Found"));

        mockMvc.perform(get("/api/v1/catalog/not-a-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(
                        "Invalid value for parameter 'id'"));

        mockMvc.perform(get("/api/v1/catalog")
                        .param("sort", "description,asc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(
                        org.hamcrest.Matchers.containsString("Unsupported sort field")));

        mockMvc.perform(get("/api/v1/catalog").param("size", "101"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/admin/catalog")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Malformed JSON request"));
    }

    @Test
    void categoriesEndpointReturnsReferenceData() throws Exception {
        mockMvc.perform(get("/api/v1/catalog/categories"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].slug").exists());
    }

    private void insertItem(String id, String title, int year, boolean active) {
        jdbc.update("""
                INSERT INTO catalog_items
                    (id, title, category_id, release_year, active)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (id) DO NOTHING
                """, UUID.fromString(id), title, CATEGORY_ID, year, active);
    }

    private void insertTag(String itemId, String tag) {
        jdbc.update("""
                INSERT INTO catalog_item_tags (catalog_item_id, tag)
                VALUES (?, ?)
                ON CONFLICT DO NOTHING
                """, UUID.fromString(itemId), tag);
    }
}
