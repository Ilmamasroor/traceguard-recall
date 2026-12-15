import type { Pull } from './api';
import { type Act, Confirm, Tag } from './parts';

export function Pulls({ pulls, act }: { pulls: Pull[]; act: Act }) {
  if (!pulls.length) return <p className="quiet">No pull requests checked yet.</p>;
  return (
    <>
      <p className="lead">The merge gate asks for a security review when code written with untrusted context touches a sensitive file.</p>
      {pulls.map((pull) => (
        <article key={`${pull.repo}${pull.number}${pull.headSha}`}>
          <div className="row">
            <h2>{pull.title}</h2>
            <Tag tone={pull.state === 'success' ? 'good' : 'bad'}>{pull.state === 'success' ? 'can merge' : 'blocked'}</Tag>
          </div>
          <p className="mono">{pull.repo} #{pull.number}, commit {pull.headSha.slice(0, 7)}</p>
          {pull.reasons.map((reason) => <p key={reason}>{reason}</p>)}
          {pull.reviewer && <p className="quiet">Approved by {pull.reviewer}: {pull.approvalReason}</p>}
          <details><summary>{pull.files.length} changed {pull.files.length === 1 ? 'file' : 'files'}</summary><pre>{pull.files.join('\n')}</pre></details>
          {pull.state !== 'success' && !pull.reviewer && (
            <Confirm label="Approve after review"
              fields={[{ name: 'reviewer', label: 'Reviewer' }, { name: 'reason', label: 'Reason' }]}
              submit={(values) => act(`/pulls/${pull.number}/approve?repo=${encodeURIComponent(pull.repo)}`, { ...values, headSha: pull.headSha })} />
          )}
        </article>
      ))}
    </>
  );
}
