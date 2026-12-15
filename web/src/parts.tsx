import { useState, type ReactNode } from 'react';

export type Act = (path: string, body: unknown) => Promise<string>;

export const KINDS: Record<string, string> = {
  ISSUE: 'GitHub issue', README: 'README', RULES_FILE: 'Agent rules file', MCP_RESULT: 'MCP result', WEB_PAGE: 'Web page',
  WEB_SEARCH: 'Web search', OUTSIDE_FILE: 'Outside file', COMMAND_OUTPUT: 'Command output',
};

export function Tag({ tone, children }: { tone: 'good' | 'warn' | 'bad' | 'plain'; children: ReactNode }) {
  return <span className={`tag ${tone}`}>{children}</span>;
}

/** Captured text is hostile input: it is shown as plain text, with hidden characters made visible. */
export function Captured({ text }: { text: string }) {
  const parts = text.split(/([\p{Cf}\u{FE00}-\u{FE0F}\u{E0100}-\u{E01EF}])/u);
  return (
    <pre className="captured">{parts.map((part, i) => (i % 2
      ? <mark key={i}>U+{part.codePointAt(0)!.toString(16).toUpperCase().padStart(4, '0')}</mark>
      : part))}</pre>
  );
}

/** A button that asks for the details the server needs before it runs. */
export function Confirm({ label, fields, submit }: {
  label: string; fields: { name: string; label: string; options?: string[] }[];
  submit: (values: Record<string, string>) => Promise<string>;
}) {
  const [open, setOpen] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  if (!open) return <button onClick={() => setOpen(true)}>{label}</button>;
  return (
    <form className="confirm" onSubmit={async (event) => {
      event.preventDefault();
      const values = Object.fromEntries(new FormData(event.currentTarget)) as Record<string, string>;
      setBusy(true);
      const message = await submit(values);
      setBusy(false);
      setError(message);
      if (!message) setOpen(false);
    }}>
      {fields.map((field, i) => (
        <label key={field.name}>{field.label}
          {field.options
            ? <select name={field.name} defaultValue={field.options[0]}>{field.options.map((o) => <option key={o}>{o}</option>)}</select>
            : <input name={field.name} required autoFocus={i === 0} autoComplete="off" />}
        </label>
      ))}
      <div className="buttons">
        <button disabled={busy}>{busy ? 'Working…' : label}</button>
        <button type="button" className="secondary" onClick={() => setOpen(false)}>Cancel</button>
      </div>
      {error && <p className="problem" role="alert">{error}</p>}
    </form>
  );
}
