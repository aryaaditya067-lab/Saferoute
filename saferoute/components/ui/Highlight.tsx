/** Text whose *starred* part is in the brand colour, so each language can put it where it belongs. */
export function Highlight({ text }: { text: string }) {
  return text.split("*").map((part, i) =>
    i % 2 ? (
      <span key={i} className="text-brand">
        {part}
      </span>
    ) : (
      part
    ),
  );
}
