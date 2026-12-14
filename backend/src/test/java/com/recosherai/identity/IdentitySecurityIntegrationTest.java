package com.recosherai.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import jakarta.servlet.http.Cookie;

/**
 * HTTP-level verification of Phase 7 authentication, authorization, CSRF,
 * ownership, feedback normalization, personalization fallback, and account
 * deletion. The full security filter chain is exercised through MockMvc.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
@Transactional
class IdentitySecurityIntegrationTest {

    private static final UUID MOVIES = UUID.fromString("30000000-0000-4000-8000-000000000001");
    private static final UUID GAMES = UUID.fromString("30000000-0000-4000-8000-000000000002");
    private static final UUID LANTERN = UUID.fromString("40000000-0000-4000-8000-000000000001");
    private static final UUID DEEP = UUID.fromString("40000000-0000-4000-8000-000000000002");
    private static final UUID HIDDEN = UUID.fromString("40000000-0000-4000-8000-000000000003");

    private static final String USER_PASSWORD = "correct horse battery staple";
    private static final String ADMIN_USERNAME = "bootstrap-admin";
    private static final String ADMIN_PASSWORD = "bootstrap password 123";

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:1.0.0-pg17"))
            .withDatabaseName("recosphere_identity")
            .withUsername("recosphere")
            .withPassword("test-password");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.flyway.locations", () -> "classpath:db/migration");
        // Keep BCrypt cheap and the limiter out of the way in tests.
        registry.add("recosphere.security.bcrypt-strength", () -> "10");
        registry.add("recosphere.security.login-rate-limit", () -> "1000");
        registry.add("recosphere.security.registration-rate-limit", () -> "1000");
        registry.add("recosphere.security.bootstrap-admin-username", () -> ADMIN_USERNAME);
        registry.add("recosphere.security.bootstrap-admin-password", () -> ADMIN_PASSWORD);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void seedCatalog() {
        jdbc.update("""
                INSERT INTO categories (id, slug, name) VALUES (?, 'movies', 'Movies')
                ON CONFLICT (id) DO NOTHING
                """, MOVIES);
        jdbc.update("""
                INSERT INTO categories (id, slug, name) VALUES (?, 'games', 'Games')
                ON CONFLICT (id) DO NOTHING
                """, GAMES);
        insertItem(LANTERN, "Lantern Harbor", MOVIES, true);
        insertItem(DEEP, "Mapping the Deep", MOVIES, true);
        insertItem(HIDDEN, "Hidden Signal", GAMES, false);
    }

    @Test
    void registrationStoresOnlyAHashAndRejectsDuplicateUsernames() throws Exception {
        SignedIn anonymous = anonymousSession();

        mockMvc.perform(post("/api/v1/auth/register")
                        .session(anonymous.session())
                        .cookie(anonymous.csrfCookie())
                        .header("X-XSRF-TOKEN", anonymous.csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerBody("Alice", USER_PASSWORD)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.username").value("alice"))
                .andExpect(jsonPath("$.role").value("USER"));

        mockMvc.perform(post("/api/v1/auth/register")
                        .session(anonymous.session())
                        .cookie(anonymous.csrfCookie())
                        .header("X-XSRF-TOKEN", anonymous.csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerBody("ALICE", USER_PASSWORD)))
                .andExpect(status().isConflict());

        String hash = jdbc.queryForObject(
                "SELECT password_hash FROM users WHERE username = 'alice'", String.class);
        assertThat(hash).startsWith("$2");
        assertThat(hash).doesNotContain(USER_PASSWORD);

        // A client cannot assign itself a role; the field is ignored and the
        // account is always created as USER.
        mockMvc.perform(post("/api/v1/auth/register")
                        .session(anonymous.session())
                        .cookie(anonymous.csrfCookie())
                        .header("X-XSRF-TOKEN", anonymous.csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"mallory","password":"correct horse battery staple","role":"ADMIN"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("USER"));
    }

    @Test
    void registrationRejectsWeakPasswordsAndMalformedUsernames() throws Exception {
        SignedIn anonymous = anonymousSession();

        mockMvc.perform(post("/api/v1/auth/register")
                        .session(anonymous.session())
                        .cookie(anonymous.csrfCookie())
                        .header("X-XSRF-TOKEN", anonymous.csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerBody("bob", "short")))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/auth/register")
                        .session(anonymous.session())
                        .cookie(anonymous.csrfCookie())
                        .header("X-XSRF-TOKEN", anonymous.csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerBody("bad name", USER_PASSWORD)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void anonymousRequestsToProtectedApisAreRejected() throws Exception {
        mockMvc.perform(get("/api/v1/users/me/preferences"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/users/me/feedback"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/users/me/recommendations"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/admin/embeddings/status"))
                .andExpect(status().isUnauthorized());
        // Public Phase 1-6 surfaces remain public.
        mockMvc.perform(get("/api/v1/catalog"))
                .andExpect(status().isOk());
    }

    @Test
    void loginRequiresCsrfAndLogoutInvalidatesTheSession() throws Exception {
        SignedIn anonymous = anonymousSession();
        register(anonymous, "carol", USER_PASSWORD);

        // Without the CSRF header the login form post is rejected.
        mockMvc.perform(post("/api/v1/auth/login")
                        .session(anonymous.session())
                        .cookie(anonymous.csrfCookie())
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("username", "carol")
                        .param("password", USER_PASSWORD))
                .andExpect(status().isForbidden());

        SignedIn carol = login("carol", USER_PASSWORD);
        mockMvc.perform(get("/api/v1/auth/me").session(carol.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("carol"))
                .andExpect(jsonPath("$.role").value("USER"));

        mockMvc.perform(post("/api/v1/auth/logout")
                        .session(carol.session())
                        .cookie(carol.csrfCookie())
                        .header("X-XSRF-TOKEN", carol.csrf()))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/auth/me").session(carol.session()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void wrongPasswordsAreRejectedWithoutRevealingWhetherTheUserExists() throws Exception {
        SignedIn anonymous = anonymousSession();
        register(anonymous, "dave", USER_PASSWORD);

        mockMvc.perform(post("/api/v1/auth/login")
                        .session(anonymous.session())
                        .cookie(anonymous.csrfCookie())
                        .header("X-XSRF-TOKEN", anonymous.csrf())
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("username", "dave")
                        .param("password", "wrong password 123"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid username or password"));

        mockMvc.perform(post("/api/v1/auth/login")
                        .session(anonymous.session())
                        .cookie(anonymous.csrfCookie())
                        .header("X-XSRF-TOKEN", anonymous.csrf())
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("username", "nobody-here")
                        .param("password", "wrong password 123"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid username or password"));
    }

    @Test
    void regularUsersAreDeniedAdminEndpoints() throws Exception {
        SignedIn anonymous = anonymousSession();
        register(anonymous, "erin", USER_PASSWORD);

        SignedIn erin = login("erin", USER_PASSWORD);
        mockMvc.perform(get("/api/v1/admin/embeddings/status").session(erin.session()))
                .andExpect(status().isForbidden());

        SignedIn admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
        mockMvc.perform(get("/api/v1/admin/embeddings/status").session(admin.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCatalogItems").isNumber());
    }

    @Test
    void preferencesAreValidatedScopedToTheOwnerAndClearable() throws Exception {
        SignedIn frank = signUp("frank");
        SignedIn grace = signUp("grace");

        mockMvc.perform(put("/api/v1/users/me/preferences")
                        .session(frank.session())
                        .cookie(frank.csrfCookie())
                        .header("X-XSRF-TOKEN", frank.csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"categoryPreferences":["movies"],"textPreference":"  slow   sci-fi  "}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.textPreference").value("slow sci-fi"))
                .andExpect(jsonPath("$.categories[0].slug").value("movies"));

        mockMvc.perform(get("/api/v1/users/me/preferences").session(frank.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categories.length()").value(1))
                .andExpect(jsonPath("$.textPreference").value("slow sci-fi"));

        // A different account never sees another user's profile.
        mockMvc.perform(get("/api/v1/users/me/preferences").session(grace.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categories.length()").value(0))
                .andExpect(jsonPath("$.textPreference").doesNotExist());

        mockMvc.perform(put("/api/v1/users/me/preferences")
                        .session(frank.session())
                        .cookie(frank.csrfCookie())
                        .header("X-XSRF-TOKEN", frank.csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"categoryPreferences":["unknown-category"]}
                                """))
                .andExpect(status().isBadRequest());

        mockMvc.perform(put("/api/v1/users/me/preferences")
                        .session(frank.session())
                        .cookie(frank.csrfCookie())
                        .header("X-XSRF-TOKEN", frank.csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"categoryPreferences":["a","b","c","d","e","f","g"]}
                                """))
                .andExpect(status().isBadRequest());

        mockMvc.perform(delete("/api/v1/users/me/preferences")
                        .session(frank.session())
                        .cookie(frank.csrfCookie())
                        .header("X-XSRF-TOKEN", frank.csrf()))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/users/me/preferences").session(frank.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categories.length()").value(0))
                .andExpect(jsonPath("$.textPreference").doesNotExist());
    }

    @Test
    void feedbackIsIdempotentNormalizedAndRemovable() throws Exception {
        SignedIn heidi = signUp("heidi");

        feedback(heidi, LANTERN, "LIKE");
        feedback(heidi, LANTERN, "LIKE");
        feedback(heidi, LANTERN, "SAVE");

        mockMvc.perform(get("/api/v1/users/me/feedback").session(heidi.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].item.id").value(LANTERN.toString()))
                // Saving after a like keeps the saved flag and clears the
                // one-dimensional sentiment, so one item is never both a
                // positive and a negative preference.
                .andExpect(jsonPath("$[0].saved").value(true))
                .andExpect(jsonPath("$[0].sentiment").doesNotExist());

        feedback(heidi, LANTERN, "DISLIKE");
        mockMvc.perform(get("/api/v1/users/me/feedback").session(heidi.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].sentiment").value("DISLIKE"))
                .andExpect(jsonPath("$[0].saved").value(false));

        mockMvc.perform(delete("/api/v1/users/me/feedback/" + LANTERN)
                        .session(heidi.session())
                        .cookie(heidi.csrfCookie())
                        .header("X-XSRF-TOKEN", heidi.csrf()))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/users/me/feedback").session(heidi.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void feedbackValidatesThatTheItemExistsAndIsActive() throws Exception {
        SignedIn ivan = signUp("ivan");

        mockMvc.perform(post("/api/v1/users/me/feedback")
                        .session(ivan.session())
                        .cookie(ivan.csrfCookie())
                        .header("X-XSRF-TOKEN", ivan.csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(feedbackBody(UUID.randomUUID(), "LIKE")))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/v1/users/me/feedback")
                        .session(ivan.session())
                        .cookie(ivan.csrfCookie())
                        .header("X-XSRF-TOKEN", ivan.csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(feedbackBody(HIDDEN, "LIKE")))
                .andExpect(status().isBadRequest());

        // Removal must work even for an item that has since been deactivated.
        mockMvc.perform(delete("/api/v1/users/me/feedback/" + HIDDEN)
                        .session(ivan.session())
                        .cookie(ivan.csrfCookie())
                        .header("X-XSRF-TOKEN", ivan.csrf()))
                .andExpect(status().isNoContent());
    }

    @Test
    void feedbackRequiresACsrfTokenEvenWhenAuthenticated() throws Exception {
        SignedIn judy = signUp("judy");

        mockMvc.perform(post("/api/v1/users/me/feedback")
                        .session(judy.session())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(feedbackBody(LANTERN, "LIKE")))
                .andExpect(status().isForbidden());
    }

    @Test
    void personalizedRecommendationsUseAggregateCollaborativeEvidence() throws Exception {
        UUID echo = UUID.fromString("40000000-0000-4000-8000-000000000004");
        insertItem(echo, "Echo Line", MOVIES, true);

        SignedIn requester = signUp("collab_requester");
        SignedIn otherOne = signUp("collab_other_one");
        SignedIn otherTwo = signUp("collab_other_two");

        for (SignedIn other : java.util.List.of(otherOne, otherTwo)) {
            feedback(other, LANTERN, "LIKE");
            feedback(other, DEEP, "LIKE");
            feedback(other, echo, "LIKE");
        }
        feedback(requester, LANTERN, "LIKE");
        feedback(requester, DEEP, "LIKE");

        mockMvc.perform(get("/api/v1/users/me/recommendations").session(requester.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.strategy").value("collaborative"))
                .andExpect(jsonPath("$.personalized").value(true))
                .andExpect(jsonPath("$.fallback").value(false))
                .andExpect(jsonPath("$.collaborative.applied").value(true))
                .andExpect(jsonPath("$.collaborative.reason").value(
                        org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.collaborative.minSupport").value(2))
                .andExpect(jsonPath("$.collaborative.seedCount").value(2))
                .andExpect(jsonPath("$.content[*].item.id",
                        org.hamcrest.Matchers.hasItem(echo.toString())))
                .andExpect(jsonPath("$.content[*].item.id",
                        org.hamcrest.Matchers.not(
                                org.hamcrest.Matchers.hasItem(LANTERN.toString()))))
                .andExpect(jsonPath("$.content[*].item.id",
                        org.hamcrest.Matchers.not(
                                org.hamcrest.Matchers.hasItem(DEEP.toString()))))
                .andExpect(jsonPath("$.content[0].signals.collaborativeApplied").value(true))
                .andExpect(jsonPath("$.content[0].signals.collaborativeSupport").value(2));
    }

    @Test
    void personalizedRecommendationsFallBackToDiscoveryWithoutSignals() throws Exception {
        SignedIn kim = signUp("kim");

        mockMvc.perform(get("/api/v1/users/me/recommendations").session(kim.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.strategy").value("discovery"))
                .andExpect(jsonPath("$.personalized").value(false))
                .andExpect(jsonPath("$.fallback").value(true))
                .andExpect(jsonPath("$.notice").value(
                        org.hamcrest.Matchers.containsString("No stored preferences")));
    }

    @Test
    void personalizedRecommendationsExcludeSavedAndDislikedItems() throws Exception {
        SignedIn leo = signUp("leo");
        feedback(leo, LANTERN, "SAVE");
        feedback(leo, DEEP, "DISLIKE");

        mockMvc.perform(get("/api/v1/users/me/recommendations").session(leo.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].item.id",
                        org.hamcrest.Matchers.not(
                                org.hamcrest.Matchers.hasItem(LANTERN.toString()))))
                .andExpect(jsonPath("$.content[*].item.id",
                        org.hamcrest.Matchers.not(
                                org.hamcrest.Matchers.hasItem(DEEP.toString()))))
                .andExpect(jsonPath("$.personalized").value(false))
                .andExpect(jsonPath("$.fallback").value(true));
    }

    @Test
    void accountDeletionRequiresThePasswordAndRemovesOnlyOwnedData() throws Exception {
        SignedIn mia = signUp("mia");
        feedback(mia, LANTERN, "LIKE");
        UUID miaId = jdbc.queryForObject(
                "SELECT id FROM users WHERE username = 'mia'", UUID.class);

        mockMvc.perform(delete("/api/v1/users/me")
                        .session(mia.session())
                        .cookie(mia.csrfCookie())
                        .header("X-XSRF-TOKEN", mia.csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"wrong password 123\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete("/api/v1/users/me")
                        .session(mia.session())
                        .cookie(mia.csrfCookie())
                        .header("X-XSRF-TOKEN", mia.csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"" + USER_PASSWORD + "\"}"))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/auth/me").session(mia.session()))
                .andExpect(status().isUnauthorized());

        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM users WHERE username = 'mia'", Long.class)).isZero();
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM user_item_feedback WHERE user_id = ?",
                Long.class, miaId)).isZero();
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM catalog_items", Long.class)).isEqualTo(3L);
    }

    private void insertItem(UUID id, String title, UUID categoryId, boolean active) {
        jdbc.update("""
                INSERT INTO catalog_items (id, title, category_id, active)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (id) DO NOTHING
                """, id, title, categoryId, active);
    }

    private SignedIn anonymousSession() throws Exception {
        MockHttpSession session = new MockHttpSession();
        MvcResult result = mockMvc.perform(get("/api/v1/auth/csrf").session(session))
                .andExpect(status().isNoContent())
                .andReturn();
        String token = null;
        for (Cookie cookie : result.getResponse().getCookies()) {
            if ("XSRF-TOKEN".equals(cookie.getName())) {
                token = cookie.getValue();
            }
        }
        assertThat(token).as("csrf cookie").isNotBlank();
        return new SignedIn(session, token);
    }

    private void register(SignedIn anonymous, String username, String password) throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .session(anonymous.session())
                        .cookie(anonymous.csrfCookie())
                        .header("X-XSRF-TOKEN", anonymous.csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerBody(username, password)))
                .andExpect(status().isCreated());
    }

    private SignedIn signUp(String username) throws Exception {
        SignedIn anonymous = anonymousSession();
        register(anonymous, username, USER_PASSWORD);
        return login(username, USER_PASSWORD);
    }

    private SignedIn login(String username, String password) throws Exception {
        SignedIn anonymous = anonymousSession();
        String beforeLoginSessionId = anonymous.session().getId();
        mockMvc.perform(post("/api/v1/auth/login")
                        .session(anonymous.session())
                        .cookie(anonymous.csrfCookie())
                        .header("X-XSRF-TOKEN", anonymous.csrf())
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("username", username)
                        .param("password", password)
                        // MockMvc does not mark the supplied session as a real
                        // requested session id; do it so the container-style
                        // session fixation check runs exactly as in production.
                        .with(request -> {
                            ((org.springframework.mock.web.MockHttpServletRequest) request)
                                    .setRequestedSessionIdValid(true);
                            return request;
                        }))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value(username));
        assertThat(anonymous.session().getId())
                .as("session fixation protection rotates the session id at login")
                .isNotEqualTo(beforeLoginSessionId);
        return anonymous;
    }

    private void feedback(SignedIn user, UUID itemId, String action) throws Exception {
        mockMvc.perform(post("/api/v1/users/me/feedback")
                        .session(user.session())
                        .cookie(user.csrfCookie())
                        .header("X-XSRF-TOKEN", user.csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(feedbackBody(itemId, action)))
                .andExpect(status().isOk());
    }

    private static String registerBody(String username, String password) {
        return "{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}";
    }

    private static String feedbackBody(UUID itemId, String action) {
        return "{\"itemId\":\"" + itemId + "\",\"action\":\"" + action + "\"}";
    }

    private record SignedIn(MockHttpSession session, String csrf) {
        Cookie csrfCookie() {
            return new Cookie("XSRF-TOKEN", csrf);
        }
    }
}
