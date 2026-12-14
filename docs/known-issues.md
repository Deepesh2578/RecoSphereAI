# Known issues and deferred work

## Phase 10

1. **Local single-host deployment only.** HTTPS is served on
   `https://localhost:8443` with a locally generated CA. The certificate is not
   publicly trusted, covers only `localhost` and `127.0.0.1` (not `::1` or other
   hostnames), and trust import/removal is manual. Do not expose it beyond the
   loopback interface.
2. **Sessions and rate limiting remain in memory.** A backend restart signs
   everyone out, and multiple instances would not share sessions or counters.
   Redis/Spring Session were deliberately not added because the app does not use
   Redis.
3. **One rate-limit bucket on loopback.** nginx overwrites `X-Forwarded-For` with
   the direct peer address, and every local browser appears as `127.0.0.1`. The
   limiter is therefore effectively global on this host. That is acceptable for
   one trusted operator; it is not per-user limiting.
4. **Backups are manual and same-host.** `backup.ps1` writes a compressed dump
   plus SHA-256 sidecar to `infrastructure/data/backups`; the rehearsal restores
   into a disposable database and drops it. There is no PITR, off-host copy,
   encryption at rest, scheduled backup, or one-command live restore.
5. **Scans were one-off.** OSV (99 runtime dependency purls, 0 findings) and
   `npm audit` (0 vulnerabilities) ran during Phase 10. Docker Scout required
   authentication and was unavailable. There is no CI vulnerability gate or
   continuous image scanning.
6. **No observability stack.** ECS JSON logs only; no metrics pipeline, tracing,
   alerting, or log aggregation. Health endpoints are the only operational
   signal.
7. **Docker health checks do not restart a failed container.** Compose reports
   `unhealthy`, but `restart: unless-stopped` does not act on health status. An
   operator or an external supervisor must intervene.
8. **The deployment validator is configuration-only.** It cannot query database
   role attributes; those are verified separately with SQL. It also cannot prove
   TLS, DNS, or host-firewall configuration.
9. **HSTS is deliberately short (1 hour).** A long max-age or preload with a
   local CA would be harmful. Public deployment needs a real CA, a longer
   max-age, and a deliberate preload decision.
10. **Ollama health is reachability-only.** The indicator checks
    `/api/version` with capped timeouts; it does not prove the embedding model is
    present or correct. Missing/broken models degrade semantic and hybrid paths.
11. **No WAF, IDS, audit trail, MFA, account lockout, or independent penetration
    test.** The deployment guard, TLS, and least-privilege roles are hardening
    steps, not a certification.
12. **Forwarded-header trust is a contract.** `TrustedProxyClientIpFilter` accepts
    the last `X-Forwarded-For` hop only from `172.28.0.10/32`. Changing the proxy
    address, subnet, or header format requires updating
    `TRUSTED_PROXY_CIDRS` and the nginx config together.
13. **Images are pinned by digest, but not signed or SBOM-verified.** Base-image
    digests were recorded and used; there is no cosign/attestation gate.
14. **Verified on Windows + Docker Desktop only.** The scripts are PowerShell and
    the TLS trust instructions are Windows-specific; no Linux/macOS deployment was
    tested.
15. **Disk headroom is tight.** C: fell to about 1.8 GB during image work (below
    the 3 GB guard) and was restored to about 3.8 GB by clearing safe caches
    (VS Code cached VSIXs, npm cache, temp files older than three days). E: has
    about 150 GB free. Re-check C: before further Docker builds.
16. **Development stack is unchanged and still HTTP.** `docker-compose.yml`,
    ports 8081/5433/6379, the in-memory session behaviour, and the dev
    `change-me` password remain development-only. SecureAuth's port 8080 was not
    touched.

## Phase 9


1. **All evaluation data is synthetic.** Five deterministic generators vary
   density, popularity skew, noise, dislikes, conflicting holdouts, and cold
   start. No real user or catalog interaction data exists (live database: 0
   users, 0 feedback, 0 preferences), so these numbers cannot estimate real
   ranking quality.
2. **Relevance is binary and constructed.** Held-out interactions define
   relevant items. There are no graded judgments, no annotators, and no
   business outcomes. NDCG therefore uses binary gains.
3. **Small populations.** Datasets contain 24–40 users and 40–80 items. Each
   metric is an average over a small deterministic sample; no confidence
   intervals or significance tests are reported.
4. **Robustness sweeps are bounded, not exhaustive.** Two datasets are swept
   over hybrid weights, support, similarity floor, and MMR lambda. The larger
   effects came from `min-support=3` and MMR lambda, not from the hybrid
   `0.65/0.35` split. This is not enough evidence to change production defaults,
   which are retained.
5. **Rank stability is measured by top-K Jaccard overlap.** It captures set
   churn, not graded rank movement or user-visible stability over time.
6. **`min-z-score=0.0` remains aggressive.** The relative gate admits any
   candidate that clears the absolute similarity floor. Phase 9 reports this
   preflight finding but does not change it without broader evidence.
7. **Collaborative confidence can favour popular items.** Support smoothing
   reduces singleton influence but does not remove popularity bias; Gini and
   top-decile share are reported, not corrected.
8. **No popularity penalty was added.** A penalty would be a speculative
   ranking change; the evaluation reports concentration instead.
9. **Cold-item evaluation is thin.** Cold items have no training feedback by
   construction, and only a few held-out rows make cold-item recall measurable.
   Cold-start results are descriptive, not a cold-start benchmark.
10. **Diversity is geometric.** Intra-list diversity is mean pairwise
    `1 - cosine`. MMR can change the top-K set as well as the order, so
    diversity and relevance trade-offs are dataset-specific.
11. **Performance profiling is cold-JVM and single-host.** The profile reports
    p50/p95 and prepared-statement counts on one dataset with no concurrency.
    It asserts no latency threshold, so it is not a capacity or SLA benchmark.
12. **No production evaluation module.** The harness, generators, artifacts, and
    contract tests live under `backend/src/test`. No runtime endpoint, metric
    store, or dashboard was added.
13. **Concurrent live checks remain rate-limited.** Registration is limited to
    5 per 60 seconds; live verification scripts must observe that window.

## Phase 8

1. **On-demand collaborative query.** Item-item similarity is computed per
   request from feedback; there is no precomputed similarity table. It is
   bounded by the feedback guard (50,000 positive rows), candidate limit (100),
   and a 2-second statement timeout, but it is still a self-join over explicit
   feedback and will need a different access path at much larger scale.
2. **No matrix factorization or learned recommender.** The baseline is a
   transparent cosine over damped explicit-feedback vectors. Sparse users get
   little or no collaborative evidence, and the content path remains the
   fallback by design.
3. **Cold-start collaboration needs two seeds and two other users.** A user with
   fewer than two positive seeds, or with no supported co-preference partners,
   gets content-only results and a reason code. This is expected, not a failure.
4. **Default hybrid weights are untuned.** `0.65/0.35` is a deliberate starting
   point, not a fitted choice. There is no real-data evaluation to support it.
5. **Collaborative evidence is population-dependent.** An item can surface from
   two other users' co-preference. The support gate limits singleton exposure,
   but it does not prove that two users are representative.
6. **Similarity floor and smoothing are corpus-specific.** `0.05` and `1.0` were
   chosen for this baseline and should be rechecked with a different feedback
   distribution.
7. **No implicit signals.** Views, clicks, dwell time, and impressions are not
   collected, so collaborative quality depends entirely on explicit LIKE/SAVE
   actions.
8. **Feedback volume guard is a hard cutoff.** Above 50,000 positive rows the
   stage is skipped with `feedback_volume_limit` rather than degrading
   gracefully or sampling.
9. **V7 index is item-first only.** It supports seed lookup and the bounded
   co-occurrence join; it is not a general-purpose feedback index.
10. **Evaluation is synthetic.** The multi-user holdout uses seven synthetic
    accounts, 13 items, and orthogonal vectors. Live data contains 0 users and
    0 feedback, so no real-data evaluation was possible.
11. **No collaborative UI beyond metadata.** The personalized page shows
    aggregate support and reason codes; there is no per-item explanation of
    which seeds produced the evidence, by design (that would leak peer-adjacent
    information).

## Phase 7

1. **Not production hardened.** No TLS, WAF, MFA, account lockout, audit log, or
   secrets manager. Authentication is implemented, but this is not a
   production-readiness claim.
2. **In-memory, single-node sessions.** Sessions are lost on restart and not
   shared across instances. No JWT or refresh tokens. A shared store or sticky
   sessions would be required for more than one backend instance.
3. **In-memory rate limiting.** Login/registration limits are per process and
   reset on restart.
4. **No password reset, email verification, or MFA.** A forgotten password
   needs operator intervention.
5. **No admin user-data or role-management UI.** First-admin bootstrap is an
   environment variable or a manual SQL promotion; there is no role-change API.
6. **No audit log.** Security events are not persisted.
7. **Public read surfaces remain public.** Catalog, search, and request-scoped
   recommendations are readable without an account by product decision.
8. **Preference text is user-authored.** It is stored for the owner and never
   logged, but users are warned not to enter sensitive personal data.
9. **No browser end-to-end security tests.** Authorization is exercised over
   HTTP with MockMvc/Testcontainers and the frontend has unit tests, but there is
   no automated real-browser penetration test.
10. **No account self-service beyond delete.** No username change or password
    change endpoint in Phase 7.
11. **Search failure logs can still include query text** (Phase 5 limitation).
12. **Saved-item exclusion is bounded.** Only the 200 most recent feedback rows
    are excluded; older items may reappear, with an API notice.
13. **Personalization was content-based only in Phase 7.** Phase 8 adds an
    explicit-feedback collaborative baseline and hybrid ranking; it still has no
    implicit behavior, model training, matrix factorization, or LLM
    explanations.

## Phase 6

1. **Content-based only.** Recommendations use embeddings and explicit
   preferences. There is no collaborative filtering, matrix factorization,
   behaviour/click/view tracking, or learned ranker. This is scope, not an
   oversight.
2. **No persistent preferences or profiles.** Every request must resend its
   preferences. Nothing is stored or associated with a user, so there is no
   cross-session personalization.
3. **Thresholds are corpus-specific.** The `0.60` cosine floor and `0.78`/`0.82`
   negative thresholds were chosen after observing this catalog's anisotropic
   similarity distribution. A new model, corpus, or normalization requires
   recalibration; these are not universal constants.
4. **Scores are not calibrated probabilities.** “Calibration” in the docs means
   affine rescaling relative to the relevance floor. Scores rank candidates; they
   are not confidence estimates.
5. **Conservative no-match behaviour.** Vague or out-of-domain text can return
   zero results rather than weak neighbours. This is deliberate, but users may
   perceive it as missing coverage.
6. **Discovery is non-personalized and recency-biased.** It is deterministic and
   category-balanced, not popular or “trending”. There is no popularity signal,
   so nothing is fabricated either.
7. **Exact scan, no ANN index.** Candidate generation is bounded SQL exact
   cosine. It is fine at 13 items but linear in eligible rows. No new migration
   or index was added in Phase 6.
8. **MMR diversity is geometric.** It uses cosine distance in embedding space,
   which may not match perceived variety. It can reorder top-K results and, on
   real data, could trade relevance for diversity.
9. **No evaluation on real users or real judgments.** The evaluation uses 16
   synthetic items and hand-built vectors. See
   [recommendation-evaluation.md](recommendation-evaluation.md).
10. **Text preferences cost one Ollama call.** There is no embedding cache,
    request coalescing, or rate limit. Similar and discovery paths make no model
    calls.
11. **Public recommendation endpoints are unauthenticated.** The request-scoped
    read surfaces remain anonymous by design; the authenticated `/users/me`
    surface was added in Phase 7. They are bounded and loopback-bound.
12. **No frontend browser end-to-end tests.** Recommendation UI tests render
    static markup and test the client/validation; they do not drive a browser
    against the live backend.
13. **Fallback can hide a missing embedding.** A positive item without a
    compatible `READY` embedding produces fallback discovery with a notice. That
    is honest but easy to miss in a UI that only scans result cards.

## Phase 5

1. **No approximate vector index.** Search uses an exact cosine scan. It is fast
   at 13 items but is linear in eligible rows and will not scale indefinitely.
   HNSW/IVFFlat requires a separate, measured decision; see
   [performance.md](performance.md).
2. **No similarity threshold.** Semantic and hybrid modes return nearest
   neighbours even for unrelated or low-information queries. A no-match control
   returned five items with similarities around 0.44-0.55. The scores are
   exposed, but the API and UI do not hide weak matches.
3. **`totalElements` is a bounded candidate count.** Each retriever is capped at
   `candidate-limit` (default 50), so the total is not an exhaustive catalog
   match count. This is deliberate for predictable work.
4. **Lexical search is English-only.** The `'english'` dictionary controls
   stemming and stop words. Other languages are not supported.
5. **Query-time category/tag weighting.** Category and tag text is not stored in
   the generated `search_vector`; it is appended at query time. This avoids a
   second source of truth but costs a lateral aggregation per query.
6. **No typo tolerance or fuzzy matching** beyond PostgreSQL stemming.
7. **No learned reranker or behavioural personalization.** RRF is unsupervised
   and query-only. Phase 6 adds content-based recommendations from explicit
   preferences, but no clicks, profiles, or feedback affect ranking.
8. **Semantic latency depends on Ollama.** Every semantic/hybrid request embeds
   the query once. There is no embedding cache, request coalescing, or rate
   limit. Concurrency will queue on the single model.
9. **Query text can appear in failure logs.** Successful queries are not logged,
   but warning/error logs include the query string. Avoid secret-bearing
   queries in shared logs.
10. **Search endpoint is unauthenticated.** It is read-only and loopback-bound,
    but there is no role check, quota, or audit trail.
11. **Evaluation is small and synthetic.** 20 items, 15 queries, binary
    incomplete judgments, K = 5. See the limitations in
    [search-evaluation.md](search-evaluation.md); do not treat the metrics as a
    benchmark.
12. **No frontend browser end-to-end tests.** Search UI tests render static
    markup and test the client/debouncer; they do not drive a real browser
    against the live backend.
13. **No search analytics.** No click-through, zero-result, or latency telemetry
    is recorded.

## Phase 4 (retained)

1. **Embedding admin endpoint was unauthenticated in the Phase 4 baseline.**
   Superseded in Phase 7: it now requires an `ADMIN` session. It is bounded to
   100 candidates and never automatic.
2. **No approximate vector index.** Vectors are stored and searched exactly, but
   there is no HNSW/IVFFlat index. Exact retrieval is deliberate at the current
   size; the decision and scaling notes are in [performance.md](performance.md).
3. **No automatic embedding for new or edited items.** An operator must run the
   bounded job. This is deliberate to avoid background GPU load.
4. **Input length is character-based, not tokenizer-based.** The builder caps
   input at 6,000 characters (~1,500 English tokens), while Ollama reports a
   2,048-token context. Very different scripts could exceed the token limit.
   Provider errors are recorded as FAILED, not silently truncated further.
5. **CPU fallback was not benchmarked.** GPU inference was verified at 100%;
   CPU behavior after a GPU failure is documented but unmeasured.
6. **NVIDIA driver is below Ollama's documented minimum.** Driver 537.70 works
   here despite docs listing 551.61+, but this is unsupported and may break on
   an Ollama update. Drivers were not changed.
7. **Model/version changes require manual configuration.** New rows are created
   for a new identity, but there is no admin UI or automated backfill across
   models, and old rows are never deleted automatically.
8. **Retry count defaults to zero.** One explicit retry can be configured, but
   transient provider failures are otherwise left as FAILED for the next run.
9. **No embedding deletion or compaction endpoint.** Deactivate an item or
   change model; rows remain until a later approved phase adds retention.
10. **Ollama writes ~2.5 KB to C:.** Its SSH identity and recommendation cache
    stay in `C:\Users\shrut\.ollama` even when `OLLAMA_MODELS` is on E:.
11. **Embedding integration tests skip when Ollama is unavailable.** A skipped
    test is not a pass; check the surefire output. Unit tests use a fake
    provider and always run.
12. **Embedding runs are synchronous.** A 100-item run blocks the request until
    completion. This is acceptable for local administration but not a job
    queue.

## Phase 3 (retained)

1. **Admin API is unauthenticated in the Phase 3 baseline.** Superseded in
   Phase 7: `/api/v1/admin/**` now requires an `ADMIN` session.
2. **Demonstration seed is enabled by default.** `application.yml` includes
   `classpath:db/seed`. Set `FLYWAY_LOCATIONS=classpath:db/migration` to run
   schema only. The seed is not benchmark data.
3. **No MovieLens data.** Nothing is downloaded automatically. MovieLens, if
   used later, is movie-domain benchmark data and must remain separate from the
   demo seed.
4. **Redis is provisioned but unused.** It is ephemeral by design. No
   application feature depends on it yet.
5. **Single-node, single-database setup.** No replication, failover, or backup
   automation.
6. **No migration rollback scripts.** Flyway migrations are forward-only.
   Recovery is restore-from-backup once backups exist.
7. **No OpenAPI/springdoc UI.** The API is documented in
   [api.md](api.md); springdoc is deferred.
8. **No ArchUnit boundaries yet.** Package boundaries are conventions until a
   later quality-gate phase.
9. **C: free space is low.** About 3.6 GB after Phase 4, below the 5 GB warning
   threshold. No cleanup was performed. Review before large Docker or model
   work.
10. **Host timezone incompatibility.** PostgreSQL 17 rejects this machine's
    legacy `Asia/Calcutta` JVM timezone alias. The app forces UTC at startup and
    Surefire uses `-Duser.timezone=UTC`. Direct jar launches must add the same
    flag unless the app's `main` method is used (it already sets UTC).
11. **Soft-deleted items appear in unfiltered API lists.** `GET /api/v1/catalog`
    with no `active` filter includes inactive rows. The catalog browser requests
    `active=true`; API consumers must opt into the same filter.
12. **Production frontend serving existed only as a development proxy until
    Phase 10.** Phase 10 adds an nginx-unprivileged static container and HTTPS
    reverse proxy for the local deployment; the Vite dev proxy remains for
    development.
13. **Mockito agent warning.** Tests pass on JDK 22, but Mockito self-attaches
    for the inline mock maker and prints a future-JDK warning. Configure it as a
    test agent when the toolchain is revisited.

## Verification constraints

- Backend integration tests use Testcontainers and require a running Docker
  engine. They are skipped when Docker is unavailable.
- Tests use separate `pgvector/pgvector:1.0.0-pg17` containers, not the Compose
  database.
- Real Ollama tests use the project-local model and skip when it is unavailable.
- The frontend tests cover formatting, the catalog client, the search client,
  debouncing, and static rendering of search states. They are not full browser
  end-to-end tests.
- Live API checks were executed with PowerShell against the packaged backend,
  Compose PostgreSQL, and the project-local Ollama server.
- Phase 10 deployment checks used `curl.exe`/OpenSSL against
  `https://localhost:8443` with the generated local CA (`-k` for convenience,
  explicit `-CAfile` verification for the certificate itself). The certificate
  is not publicly trusted.
- The backup rehearsal restores into a disposable database inside the deployment
  PostgreSQL container; it does not restore over the live database and does not
  prove an off-host disaster recovery path.
- Docker Scout vulnerability scanning was not authenticated and returned no
  results; that is reported as unavailable rather than clean.
- The search evaluation is a single seeded run; its metrics are not a benchmark.
- The recommendation evaluation is a single deterministic synthetic run over 16
  items with hand-built vectors; the Phase 8 collaborative evaluation is a
  seven-user/13-item holdout. Neither is a benchmark, and live data was empty.
  Recommendation integration tests use Testcontainers and a fake provider, so
  they do not prove live embedding quality.

## Deferred compatibility items

- LangChain4j 1.25.0 with Boot-managed Jackson 2.21.8: not used. Phase 4 uses a
  direct JDK `HttpClient` and Jackson 3, avoiding the unresolved runtime risk.
- React Router 7.18.7 is retained; React Router 8 evaluation is deferred.
- Java 22 runtime runs Java 21 bytecode by design; no separate Java 21 JDK was
  installed.
- Mockito self-attachment warning on JDK 22 remains.

## Non-goals after Phase 10

Matrix factorization, implicit behavior/click/view tracking, learned
recommenders, model training, precomputed similarity tables, recommendation
feeds, LLM-generated explanations, chat, OAuth/SSO, email verification,
password-reset email, MFA, additional embedding models, LangChain4j, model or
driver downloads beyond the single approved embedding model, public-internet
deployment, Kubernetes/cloud orchestration, distributed sessions/rate limiting,
and Phase 11 work are not implemented and require separate approval. The Phase 10
deployment is local single-host hardening only.

