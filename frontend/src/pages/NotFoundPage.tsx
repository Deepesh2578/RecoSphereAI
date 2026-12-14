import { Link } from 'react-router';

export function NotFoundPage() {
  return (
    <div className="mx-auto max-w-xl space-y-4 py-16 text-center">
      <p className="text-6xl font-black text-slate-800">404</p>
      <h1 className="text-2xl font-bold text-slate-100">Page not found</h1>
      <p className="text-slate-400">
        The route you requested does not exist in this build.
      </p>
      <Link
        to="/"
        className="inline-block rounded-lg bg-cyan-500 px-4 py-2 text-sm font-semibold text-slate-950 hover:bg-cyan-400"
      >
        Return home
      </Link>
    </div>
  );
}
