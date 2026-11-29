export default function Placeholder({ title }: { title: string }) {
  return (
    <section>
      <h1 className="text-xl font-semibold">{title}</h1>
      <p className="mt-1 text-sm text-slate-600">Not built yet. Scheduled for a later phase.</p>
    </section>
  );
}
