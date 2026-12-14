interface PhasePlaceholderPageProps {
  title: string;
  description: string;
}

export function PhasePlaceholderPage({
  title,
  description,
}: PhasePlaceholderPageProps) {
  return (
    <div className="mx-auto max-w-2xl space-y-4 py-12 text-center">
      <p className="text-xs font-semibold uppercase tracking-[0.2em] text-slate-500">
        Not implemented in this phase
      </p>
      <h1 className="text-3xl font-bold text-slate-100">{title}</h1>
      <p className="text-slate-400">{description}</p>
    </div>
  );
}
