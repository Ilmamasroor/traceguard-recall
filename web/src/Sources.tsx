import type { Item, Org } from './api';
import { type Act, Captured, Confirm, KINDS, Tag } from './parts';

export function Sources({ items, act, org }: { items: Item[]; act: Act; org: Org }) {
  if (!items.length) return <p className="quiet">Nothing captured yet. Outside text that a coding agent reads will appear here.</p>;
  return (
    <>
      <p className="lead">Outside text that coding agents read in {org === 'org-a' ? 'Organisation A' : 'Organisation B'}. Flag a source to recall the code it may have influenced.</p>
      {items.map((item) => (
        <article key={item.id}>
          <div className="row">
            <h2>{KINDS[item.kind] ?? item.kind}</h2>
            {item.risk && <Tag tone={item.risk === 'HIGH' ? 'bad' : item.risk === 'MEDIUM' ? 'warn' : 'plain'}>{item.risk.toLowerCase()} risk</Tag>}
            {item.flagged && <Tag tone="bad">flagged as malicious</Tag>}
          </div>
          <p className="mono">{item.locator}</p>
          <p className="quiet">
            Read in {item.sessions} {item.sessions === 1 ? 'session' : 'sessions'}, linked to {item.mergedHunks} merged {item.mergedHunks === 1 ? 'hunk' : 'hunks'}.
            {item.riskReason && ` Risk label from ${item.riskSource === 'ai' ? 'the AI model' : 'built-in rules'}: ${item.riskReason}.`}
          </p>
          <details><summary>Show the captured text</summary><Captured text={item.text} /></details>
          {!item.flagged && (
            <Confirm label="Flag and recall"
              fields={[{ name: 'reason', label: 'Why is it malicious?' }, { name: 'severity', label: 'Severity', options: ['HIGH', 'CRITICAL', 'MEDIUM', 'LOW'] }]}
              submit={(values) => act(`/items/${item.id}/flag`, values)} />
          )}
        </article>
      ))}
    </>
  );
}
