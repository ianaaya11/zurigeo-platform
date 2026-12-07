/** Segmented toggle. `undefined` is the "all" option. */
export function Seg<T extends string>({ label, options, value, onChange }: {
  label: string;
  options: { value: T | undefined; text: string }[];
  value: T | undefined;
  onChange: (v: T | undefined) => void;
}) {
  return (
    <div className="seg" role="group" aria-label={label}>
      {options.map((o) => (
        <button key={o.text} type="button" aria-pressed={o.value === value} onClick={() => onChange(o.value)}>
          {o.text}
        </button>
      ))}
    </div>
  );
}
