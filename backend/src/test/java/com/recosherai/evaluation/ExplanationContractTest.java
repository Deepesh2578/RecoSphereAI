package com.recosherai.evaluation;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.recosherai.identity.persistence.PositiveSeed;
import com.recosherai.recommendation.api.RecommendationItem;
import com.recosherai.recommendation.api.RecommendationRequest;
import com.recosherai.recommendation.api.RecommendationResponse;
import com.recosherai.recommendation.api.RecommendationSignals;

/**
 * Contract tests between explanations and the signals they describe.
 *
 * <p>Every phrase must be backed by a populated signal on the same item. The
 * tests also reject peer identities, unsupported similar-user or consensus
 * claims, and causal language. This is validation of generated text, not a
 * natural-language quality judgment.</p>
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@Transactional
class ExplanationContractTest extends AbstractEvaluationIntegrationTest {

    private static final int K = 5;
    private static final Pattern POSITIVE_COSINE =
            Pattern.compile("Similar to [^(]*\\(cosine ([0-9]+\\.[0-9]+)\\)");
    private static final Pattern TEXT_COSINE =
            Pattern.compile("declared text preference \\(cosine ([0-9]+\\.[0-9]+)\\)");
    private static final Pattern COLLABORATIVE_SCORE =
            Pattern.compile("collaborative score ([0-9]+\\.[0-9]+)");
    private static final Pattern SUPPORT =
            Pattern.compile("(\\d+) other users?");

    /**
     * Claims that are not supported by the current data model: they would
     * require identities, causal inference, or population-level evidence.
     */
    private static final List<String> FORBIDDEN_PHRASES = List.of(
            "because you",
            "people like you",
            "users like you",
            "similar users",
            "everyone",
            "most users",
            "all users",
            "trending",
            "popular with",
            "guaranteed",
            "will love",
            "definitely",
            "we know you");

    @Test
    void explanationsAreGroundedAndNeverExposePeers() {
        int collaborativeClaims = 0;
        int contentClaims = 0;
        int categoryClaims = 0;
        int discoveryClaims = 0;
        int coldFallbacks = 0;

        for (DatasetSpec spec : List.of(
                DatasetSpec.smallDense(),
                DatasetSpec.mediumSparse(),
                DatasetSpec.noisyConflicting(),
                DatasetSpec.coldHeavy())) {
            SyntheticDataset dataset = SyntheticDatasetGenerator.generate(spec);
            EvaluationHarness harness = harness();
            harness.resetDatabase();
            harness.seed(dataset);
            Set<String> peerIdentities = peerIdentities(dataset);

            RecommendationResponse discovery = harness.contentService().discovery(
                    null, K, true, false,
                    new com.recosherai.recommendation.api.RecommendationApplied(
                            null, List.of(), List.of(), List.of(), null, null, true, 0));
            assertDiscovery(discovery, peerIdentities, "discovery/" + spec.name());
            discoveryClaims += discovery.content().size();

            List<SyntheticUser> sampled = new ArrayList<>();
            dataset.users().stream()
                    .filter(user -> !dataset.coldUsers().contains(user.id()))
                    .limit(8)
                    .forEach(sampled::add);
            dataset.users().stream()
                    .filter(user -> dataset.coldUsers().contains(user.id()))
                    .limit(4)
                    .forEach(sampled::add);

            for (SyntheticUser user : sampled) {
                List<UUID> likes = user.trainLikes().stream().limit(10).toList();
                List<UUID> dislikes = user.trainDislikes().stream().limit(10).toList();
                List<UUID> engaged = new ArrayList<>(user.trainLikes());
                engaged.addAll(user.trainDislikes());
                RecommendationRequest request = new RecommendationRequest(
                        likes, dislikes, preferredCategories(dataset, user),
                        null, null, K, true);
                List<PositiveSeed> seeds = likes.stream()
                        .map(item -> new PositiveSeed(item, true, false))
                        .toList();
                String context = spec.name() + "/" + user.username();

                if (!likes.isEmpty()) {
                    RecommendationResponse content =
                            harness.contentService().recommend(request, engaged);
                    assertItemContracts(content, peerIdentities, context + "/content");
                }

                RecommendationResponse hybrid = harness.hybridService().recommend(
                        user.id(), request, seeds, engaged);
                assertItemContracts(hybrid, peerIdentities, context + "/hybrid");

                boolean cold = dataset.coldUsers().contains(user.id());
                if (cold) {
                    assertThat(hybrid.strategy())
                            .as("%s cold user strategy", context)
                            .isEqualTo("discovery");
                    assertThat(hybrid.collaborative().reason())
                            .as("%s cold user reason", context)
                            .isEqualTo("no_positive_seeds");
                    assertThat(hybrid.collaborative().applied())
                            .as("%s cold user collaborative", context)
                            .isFalse();
                    assertThat(hybrid.content()).isNotEmpty();
                    coldFallbacks++;
                }

                for (RecommendationItem item : hybrid.content()) {
                    String joined = joined(item);
                    if (joined.contains("overlapping explicit feedback")) {
                        collaborativeClaims++;
                    }
                    if (joined.contains("Similar to")) {
                        contentClaims++;
                    }
                    if (joined.contains("Matches preferred category")) {
                        categoryClaims++;
                    }
                }
            }
        }

        // The assertions above are vacuous if the corpus never exercises these
        // explanation paths. Fail loudly instead of reporting a false pass.
        assertThat(collaborativeClaims)
                .as("collaborative explanations exercised")
                .isPositive();
        assertThat(contentClaims).as("content explanations exercised").isPositive();
        assertThat(categoryClaims).as("category explanations exercised").isPositive();
        assertThat(discoveryClaims).as("discovery explanations exercised").isPositive();
        assertThat(coldFallbacks).as("cold-start fallbacks exercised").isPositive();
    }

    private void assertItemContracts(
            RecommendationResponse response,
            Set<String> peerIdentities,
            String context) {
        if (!"not_evaluated".equals(response.collaborative().reason())) {
            assertThat(response.collaborative().minSupport())
                    .as("%s collaborative min support", context)
                    .isGreaterThanOrEqualTo(2);
        }
        assertPeerFree(response, peerIdentities, context);

        for (RecommendationItem item : response.content()) {
            String itemContext = context + "/rank=" + item.rank();
            String joined = joined(item);
            RecommendationSignals signals = item.signals();

            assertThat(item.reasons())
                    .as("%s must have at least one explanation", itemContext)
                    .isNotEmpty();
            assertForbiddenPhrases(joined, itemContext);

            if (joined.contains("Similar to")) {
                assertThat(signals.sources())
                        .as("%s positive source", itemContext)
                        .contains("positive_item");
                assertThat(signals.positiveSimilarity())
                        .as("%s positive similarity", itemContext)
                        .isNotNull();
                assertCosineMatches(joined, POSITIVE_COSINE,
                        signals.positiveSimilarity(), itemContext);
            }
            if (joined.contains("Relevant to the declared text preference")) {
                assertThat(signals.sources())
                        .as("%s text source", itemContext)
                        .contains("text_preference");
                assertThat(signals.textSimilarity())
                        .as("%s text similarity", itemContext)
                        .isNotNull();
                assertCosineMatches(joined, TEXT_COSINE,
                        signals.textSimilarity(), itemContext);
            }
            if (joined.contains("Matches preferred category")) {
                assertThat(signals.sources())
                        .as("%s category source", itemContext)
                        .contains("category_preference");
                assertThat(signals.categoryMatch())
                        .as("%s category match", itemContext)
                        .isTrue();
            }
            if (joined.contains("Down-ranked for similarity to a negative preference")) {
                assertThat(signals.negativePenaltyApplied())
                        .as("%s negative penalty", itemContext)
                        .isTrue();
            }
            if (joined.contains("Combined content and collaborative evidence")) {
                assertThat(signals.collaborativeApplied())
                        .as("%s combined collaborative flag", itemContext)
                        .isTrue();
                assertThat(signals.contentScore())
                        .as("%s combined content score", itemContext)
                        .isNotNull();
            }
            if (joined.contains("overlapping explicit feedback")) {
                assertThat(signals.collaborativeApplied())
                        .as("%s collaborative flag", itemContext)
                        .isTrue();
                assertThat(signals.collaborativeScore())
                        .as("%s collaborative score", itemContext)
                        .isNotNull();
                assertThat(signals.collaborativeSupport())
                        .as("%s collaborative support", itemContext)
                        .isGreaterThanOrEqualTo(2);
                assertThat(signals.sources())
                        .as("%s collaborative source", itemContext)
                        .contains("collaborative");
                assertCosineMatches(joined, COLLABORATIVE_SCORE,
                        signals.collaborativeScore(), itemContext);
                Matcher support = SUPPORT.matcher(joined);
                assertThat(support.find())
                        .as("%s support count in text", itemContext)
                        .isTrue();
                assertThat(Integer.parseInt(support.group(1)))
                        .as("%s support count matches signal", itemContext)
                        .isEqualTo(signals.collaborativeSupport());
            }

            // The reverse direction: evidence must not be silently dropped
            // from the explanation.
            if (signals.sources().contains("collaborative")) {
                assertThat(signals.collaborativeApplied())
                        .as("%s collaborative source implies applied", itemContext)
                        .isTrue();
                assertThat(joined)
                        .as("%s collaborative source must be explained", itemContext)
                        .contains("overlapping explicit feedback");
            }
            if (signals.collaborativeApplied()) {
                assertThat(joined)
                        .as("%s applied collaboration must be explained", itemContext)
                        .contains("overlapping explicit feedback");
            }
            if (signals.discovery()) {
                assertThat(item.score())
                        .as("%s discovery score must stay unknown", itemContext)
                        .isNull();
                assertThat(item.reasons().getFirst())
                        .as("%s discovery explanation", itemContext)
                        .startsWith("Catalog discovery");
            }
        }
    }

    private void assertDiscovery(
            RecommendationResponse response,
            Set<String> peerIdentities,
            String context) {
        assertThat(response.strategy()).isEqualTo("discovery");
        assertThat(response.personalized()).isFalse();
        assertThat(response.collaborative().applied()).isFalse();
        assertPeerFree(response, peerIdentities, context);
        for (RecommendationItem item : response.content()) {
            String itemContext = context + "/rank=" + item.rank();
            assertThat(item.score()).as("%s score", itemContext).isNull();
            assertThat(item.signals().discovery())
                    .as("%s discovery flag", itemContext)
                    .isTrue();
            assertThat(item.signals().collaborativeApplied())
                    .as("%s discovery collaborative", itemContext)
                    .isFalse();
            assertThat(item.reasons()).isNotEmpty();
            assertThat(item.reasons().getFirst())
                    .as("%s discovery reason", itemContext)
                    .startsWith("Catalog discovery");
            assertForbiddenPhrases(joined(item), itemContext);
        }
    }

    private static void assertPeerFree(
            RecommendationResponse response, Set<String> peerIdentities, String context) {
        List<String> exposed = new ArrayList<>();
        response.content().forEach(item -> item.reasons().forEach(reason ->
                peerIdentities.stream()
                        .filter(reason::contains)
                        .forEach(exposed::add)));
        if (response.notice() != null) {
            peerIdentities.stream()
                    .filter(response.notice()::contains)
                    .forEach(exposed::add);
        }
        assertThat(exposed)
                .as("%s must not expose peer identities", context)
                .isEmpty();
    }

    private static void assertForbiddenPhrases(String text, String context) {
        String lower = text.toLowerCase(Locale.ROOT);
        for (String phrase : FORBIDDEN_PHRASES) {
            assertThat(lower)
                    .as("%s must not contain unsupported phrase '%s'", context, phrase)
                    .doesNotContain(phrase);
        }
    }

    private static void assertCosineMatches(
            String text, Pattern pattern, Double signal, String context) {
        Matcher matcher = pattern.matcher(text);
        assertThat(matcher.find())
                .as("%s numeric value in explanation", context)
                .isTrue();
        double stated = Double.parseDouble(matcher.group(1));
        assertThat(stated)
                .as("%s stated value matches signal", context)
                .isCloseTo(signal, org.assertj.core.data.Offset.offset(0.0011));
    }

    private static String joined(RecommendationItem item) {
        return String.join(" ", item.reasons());
    }

    private static Set<String> peerIdentities(SyntheticDataset dataset) {
        Set<String> identities = new LinkedHashSet<>();
        for (SyntheticUser user : dataset.users()) {
            identities.add(user.username());
            identities.add(user.id().toString());
        }
        return identities;
    }

    /** Top two categories among the user's training likes. */
    private static List<String> preferredCategories(
            SyntheticDataset dataset, SyntheticUser user) {
        Map<UUID, String> slugs = new java.util.LinkedHashMap<>();
        dataset.items().forEach(item -> slugs.put(item.id(), item.categorySlug()));
        Map<String, Integer> counts = new java.util.LinkedHashMap<>();
        for (UUID item : user.trainLikes()) {
            String slug = slugs.get(item);
            if (slug != null) {
                counts.merge(slug, 1, Integer::sum);
            }
        }
        return counts.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue(
                                java.util.Comparator.reverseOrder())
                        .thenComparing(Map.Entry.comparingByKey()))
                .limit(2)
                .map(Map.Entry::getKey)
                .toList();
    }
}
