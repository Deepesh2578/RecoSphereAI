import { Link, NavLink, Outlet, useNavigate } from 'react-router';
import { useAuth } from '../auth/useAuth';

const primaryNavigation = [
  { to: '/', label: 'Home' },
  { to: '/catalog', label: 'Catalog' },
  { to: '/search', label: 'Search' },
  { to: '/recommendations', label: 'Recommendations' },
  { to: '/for-you', label: 'For you' },
];

export function AppLayout() {
  const { status, user, signOut } = useAuth();
  const navigate = useNavigate();

  async function handleSignOut() {
    await signOut();
    navigate('/', { replace: true });
  }

  return (
    <div className="flex min-h-screen flex-col">
      <header className="border-b border-slate-800 bg-slate-950/80 backdrop-blur">
        <div className="mx-auto flex w-full max-w-6xl flex-wrap items-center gap-4 px-6 py-4">
          <Link to="/" className="flex items-center gap-2">
            <span
              aria-hidden="true"
              className="grid size-9 place-items-center rounded-xl bg-cyan-500/15 text-lg font-bold text-cyan-300 ring-1 ring-cyan-400/30"
            >
              R
            </span>
            <span className="text-lg font-semibold tracking-tight text-slate-100">
              RecoSphere<span className="text-cyan-400">AI</span>
            </span>
          </Link>

          <nav
            aria-label="Main navigation"
            className="ml-auto flex flex-wrap gap-1"
          >
            {primaryNavigation.map((item) => (
              <NavLink
                key={item.to}
                to={item.to}
                end={item.to === '/'}
                className={({ isActive }) =>
                  [
                    'rounded-lg px-3 py-2 text-sm font-medium transition-colors',
                    isActive
                      ? 'bg-cyan-500/15 text-cyan-200'
                      : 'text-slate-400 hover:bg-slate-800/70 hover:text-slate-200',
                  ].join(' ')
                }
              >
                {item.label}
              </NavLink>
            ))}
            {user?.role === 'ADMIN' ? (
              <NavLink
                to="/admin"
                className={({ isActive }) =>
                  [
                    'rounded-lg px-3 py-2 text-sm font-medium transition-colors',
                    isActive
                      ? 'bg-cyan-500/15 text-cyan-200'
                      : 'text-slate-400 hover:bg-slate-800/70 hover:text-slate-200',
                  ].join(' ')
                }
              >
                Admin
              </NavLink>
            ) : null}
          </nav>

          <div className="flex flex-wrap items-center gap-2 border-l border-slate-800 pl-4">
            {status === 'loading' ? (
              <span className="text-xs text-slate-500">Checking session…</span>
            ) : null}

            {status === 'authenticated' && user ? (
              <>
                <Link
                  to="/profile"
                  className="rounded-lg px-3 py-2 text-sm font-medium text-slate-200 hover:bg-slate-800/70"
                >
                  {user.username}
                  {user.role === 'ADMIN' ? (
                    <span className="ml-2 rounded-full bg-cyan-500/10 px-2 py-0.5 text-[10px] font-semibold uppercase tracking-wide text-cyan-300 ring-1 ring-cyan-400/20">
                      Admin
                    </span>
                  ) : null}
                </Link>
                <button
                  type="button"
                  onClick={() => void handleSignOut()}
                  className="rounded-lg border border-slate-700 px-3 py-1.5 text-xs font-medium text-slate-300 transition-colors hover:border-slate-500"
                >
                  Sign out
                </button>
              </>
            ) : null}

            {status !== 'authenticated' && status !== 'loading' ? (
              <>
                <NavLink
                  to="/login"
                  className="rounded-lg px-3 py-2 text-sm font-medium text-slate-300 hover:bg-slate-800/70"
                >
                  Sign in
                </NavLink>
                <NavLink
                  to="/register"
                  className="rounded-lg bg-cyan-500 px-3 py-2 text-sm font-semibold text-slate-950 transition-colors hover:bg-cyan-400"
                >
                  Create account
                </NavLink>
              </>
            ) : null}
          </div>
        </div>
      </header>

      <main className="mx-auto w-full max-w-6xl flex-1 px-6 py-10">
        <Outlet />
      </main>

      <footer className="border-t border-slate-800 px-6 py-6 text-center text-xs text-slate-500">
        RecoSphereAI · Phase 7 identity and personalization · Local-first,
        storage-aware
      </footer>
    </div>
  );
}
