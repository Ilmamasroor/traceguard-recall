import { useState } from 'react';
import type { Advisory, Audit, Org } from './api';
import { type Act, Captured, Tag } from './parts';

const STATUS = {
  VALID: { tone: 'good', text: 'valid' }, PENDING: { tone: 'warn', text: 'waiting for signatures' }, PROOF_FAILED: { tone: 'bad', text: 'log proof failed' },
} as const;

export function Advisories({ advisories, act, org, audit, runAudit }: {
  advisories: Advisory[]; act: Act; org: Org; audit: Audit | null; runAudit: () => Promise<void>;
}) {
  return (
    <>
      <p className="lead">An advisory counts only when enough different organisations sign it. Partners see hashes and signatures, never code or captured text.</p>
      {advisories.length > 0 && (
        <div className={`audit ${audit ? (audit.allProofsOk ? 'good' : 'bad') : ''}`} aria-live="polite">
          <button className="secondary" onClick={() => void runAudit()}>Check the log now</button>
          <span>{!audit ? 'Asks the log for every proof again and verifies it here.'
            : audit.allProofsOk ? `All proofs hold for ${audit.treeSize} log entries.` : 'A log entry no longer matches its signed root. Someone changed the log.'}</span>
        </div>
      )}
      {!advisories.length && <p className="quiet">No advisories yet.</p>}
      {advisories.map((advisory) => <Card key={advisory.bodyHash} advisory={advisory} act={act} org={org} />)}
    </>
  );
}

function Card({ advisory, act, org }: { advisory: Advisory; act: Act; org: Org }) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const status = STATUS[advisory.status];
  const signed = advisory.signatures.some((s) => s.orgId === org);
  return (
    <article>
      <div className="row">
        <h2>{advisory.advisoryId}</h2>
        <Tag tone={status.tone}>{status.text}</Tag>
        <Tag tone="plain">{advisory.severity.toLowerCase()} severity</Tag>
      </div>
      <p className="quiet">Issued by {advisory.issuedBy} on {new Date(advisory.issuedAt).toLocaleString()}</p>
      <div className="signatures">
        <strong>{advisory.signatures.length} of {advisory.threshold} signatures</strong>
        {advisory.signatures.map((s) => (
          <span key={s.orgId}>{s.orgId}: {s.logIndex === null ? 'sending to the log' : `log entry ${s.logIndex}, proof ${s.proofOk ? 'verified' : 'failed'}`}</span>
        ))}
      </div>
      {advisory.localItems.length > 0
        ? <details open={!signed}><summary>What our own agent read</summary><Captured text={advisory.localItems[0].text} /></details>
        : <p>No agent in this organisation read this source.</p>}
      <details><summary>What partners can see</summary><pre>{JSON.stringify(JSON.parse(advisory.sharedBody), null, 2)}</pre></details>
      <div className="buttons">
        {!signed && advisory.status === 'PENDING' && (
          <button disabled={busy} onClick={async () => {
            setBusy(true);
            setError(await act(`/advisories/${advisory.advisoryId}/cosign`, {}));
            setBusy(false);
          }}>{busy ? 'Signing…' : 'Co-sign this advisory'}</button>
        )}
        {advisory.reportId !== null && <a className="button" href={`#/${org}/reports/${advisory.reportId}`}>Open the recall report</a>}
      </div>
      {error && <p className="problem" role="alert">{error}</p>}
    </article>
  );
}
