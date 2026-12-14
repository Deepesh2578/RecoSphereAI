import { Link } from 'react-router';

const foundationChecks = [
  {
    title: 'Identity',
    detail:
      'Local accounts with BCrypt password hashes, server-side sessions, CSRF protection, and login rate limiting.',
  },
  {
    title: 'Preferences',
    detail:
      'Persisted category and text preferences plus explicit likes, dislikes, and saves — no behavioral tracking.',
  },
  {
    title: 'Recommendations',
    detail:
      'Content-based scoring over catalog embeddings, with negative suppression, thresholds, MMR diversity, and discovery fallback.',
  },
  {
    title: 'Privacy',
    detail:
      'Inspect and clear your own data, remove individual feedback, or delete your account immediately.',
  },
];

export function HomePage() {
  return (
    <div className="space-y-10">
      <section className="space-y-4">
        <p className="text-sm font-semibold uppercase tracking-[0.2em] text-cyan-400">
          Phase 7 · Identity and personalization
        </p>
        <h1 className="max-w-3xl text-4xl font-bold tracking-tight text-slate-50 sm:text-5xl">
          Recommendations that explain themselves.
        </h1>
        <p className="max-w-2xl text-base leading-relaxed text-slate-400">
          This build adds secure accounts, explicit preference profiles, and
          grounded personalized recommendations on top of the existing catalog,
          search, embeddings, and content-based ranker. Public catalog and search
          stay available without signing in.
        </p>
        <div className="flex flex-wrap gap-3 pt-2">
          <Link
            to="/catalog"
            className="rounded-lg bg-cyan-500 px-4 py-2 text-sm font-semibold text-slate-950 transition-colors hover:bg-cyan-400"
          >
            Browse the catalog
          </Link>
          <Link
            to="/recommendations"
            className="rounded-lg border border-slate-700 px-4 py-2 text-sm font-semibold text-slate-200 transition-colors hover:border-slate-500"
          >
            Try recommendations
          </Link>
          <Link
            to="/for-you"
            className="rounded-lg border border-slate-700 px-4 py-2 text-sm font-semibold text-slate-200 transition-colors hover:border-slate-500"
          >
            Personalized for you
          </Link>
        </div>
      </section>

      <section className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
        {foundationChecks.map((check) => (
          <article
            key={check.title}
            className="rounded-2xl border border-slate-800 bg-slate-900/60 p-5"
          >
            <h2 className="text-sm font-semibold uppercase tracking-wide text-cyan-300">
              {check.title}
            </h2>
            <p className="mt-2 text-sm leading-relaxed text-slate-400">
              {check.detail}
            </p>
          </article>
        ))}
      </section>

      <section className="rounded-2xl border border-cyan-500/20 bg-cyan-500/5 p-5">
        <h2 className="text-sm font-semibold text-cyan-200">
          What personalization uses
        </h2>
        <p className="mt-2 text-sm leading-relaxed text-cyan-100/70">
          Only signals you explicitly provide: preferred categories, optional
          text, and item likes, dislikes, or saves. Saved and liked items are
          positive evidence; disliked items are excluded. There is no
          collaborative filtering, click tracking, or hidden profiling.
        </p>
        <Link
          to="/register"
          className="mt-3 inline-block text-sm font-medium text-cyan-300 underline"
        >
          Create an account
        </Link>
      </section>
    </div>
  );
}
