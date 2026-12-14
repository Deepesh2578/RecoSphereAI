import { Link } from 'react-router';

const endpoints = [
  {
    method: 'POST',
    path: '/api/v1/admin/catalog',
    description: 'Create a catalog item.',
  },
  {
    method: 'PUT',
    path: '/api/v1/admin/catalog/{id}',
    description: 'Update or deactivate a catalog item.',
  },
  {
    method: 'DELETE',
    path: '/api/v1/admin/catalog/{id}',
    description: 'Soft-delete (deactivate) a catalog item.',
  },
  {
    method: 'GET',
    path: '/api/v1/admin/embeddings/status',
    description: 'Inspect embedding coverage.',
  },
  {
    method: 'POST',
    path: '/api/v1/admin/embeddings/run',
    description: 'Run a bounded embedding batch.',
  },
];

export function AdminPage() {
  return (
    <div className="space-y-8">
      <header className="space-y-3">
        <p className="text-sm font-semibold uppercase tracking-[0.2em] text-cyan-400">
          Phase 7 · Administration
        </p>
        <h1 className="text-3xl font-bold tracking-tight text-slate-50">
          Administrator access
        </h1>
        <p className="max-w-2xl text-sm leading-relaxed text-slate-400">
          Your account has the ADMIN role. Catalog and embedding administration
          remain API-only in this phase and require this authenticated session
          plus a CSRF token. Regular accounts receive HTTP 403 from these
          endpoints.
        </p>
      </header>

      <section className="space-y-3 rounded-2xl border border-slate-800 bg-slate-900/40 p-5">
        <h2 className="text-base font-semibold text-slate-100">
          Protected admin endpoints
        </h2>
        <ul className="divide-y divide-slate-800">
          {endpoints.map((endpoint) => (
            <li
              key={`${endpoint.method}-${endpoint.path}`}
              className="flex flex-wrap items-center gap-3 py-2 text-sm"
            >
              <span className="rounded-md bg-slate-800 px-2 py-0.5 font-mono text-xs text-cyan-300">
                {endpoint.method}
              </span>
              <code className="text-xs text-slate-300">{endpoint.path}</code>
              <span className="text-xs text-slate-500">
                {endpoint.description}
              </span>
            </li>
          ))}
        </ul>
      </section>

      <p className="text-sm text-slate-400">
        Manage your own data from the{' '}
        <Link to="/profile" className="text-cyan-300 underline">
          profile page
        </Link>
        . Phase 8 analytics and evaluation tooling are not part of this build.
      </p>
    </div>
  );
}
