/** Downloads rows as a CSV file that Excel opens correctly. */

function cell(value: string | number | null): string {
  if (typeof value === "number") return String(value);
  let text = value ?? "";
  // Reports are written by anyone: a leading = + - @ would run as a formula in a spreadsheet.
  if (/^[=+\-@\t\r]/.test(text)) text = `'${text}`;
  return /[",\r\n]/.test(text) ? `"${text.replaceAll('"', '""')}"` : text;
}

export function toCsv(head: string[], rows: Array<Array<string | number | null>>): string {
  return [head, ...rows].map((row) => row.map(cell).join(",")).join("\r\n");
}

export function downloadCsv(fileName: string, head: string[], rows: Array<Array<string | number | null>>) {
  // The byte order mark tells Excel the file is UTF-8 (Kannada place names).
  const url = URL.createObjectURL(new Blob(["\uFEFF", toCsv(head, rows)], { type: "text/csv;charset=utf-8" }));
  const link = document.createElement("a");
  link.href = url;
  link.download = fileName;
  link.click();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}
