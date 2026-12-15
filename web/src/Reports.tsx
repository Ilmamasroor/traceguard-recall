import { useEffect, useState } from 'react';
import { api, type Finding, type Label, type Org, type Report, type ReportRow } from './api';
import { Tag } from './parts';

const LABELS: Record<Label, { name: string; help: string }> = {
  POSSIBLY_INFLUENCED: { name: 'Possibly influenced', help: 'in context, and shares a distinctive name or address with the source' },
  IN_CONTEXT: { name: 'In context', help: 'written while the source was in the agent\'s context' },
  READ: { name: 'Read', help: 'the source was read earlier, but the context was cleared before this edit' },
};

export function Reports({ reports, org, open }: { reports: ReportRow[]; org: Org; open: number | null }) {
  if (open !== null) return <Detail org={org} id={open} />;
  if (!reports.length) return <p className="quiet">No recalls yet. Flag a source, or co-sign a partner's advisory.</p>;
  return (
    <>
      <p className="lead">Each report lists the code linked to one malicious source, using this organisation's data only.</p>
      {reports.map((report) => (
        <article key={report.id}>
          <div className="row"><h2>{report.advisoryId}</h2><Tag tone="plain">{report.trigger === 'LOCAL_FLAG' ? 'flagged here' : `from ${report.issuedBy}`}</Tag></div>
          <p>{report.mergedHunks} merged {report.mergedHunks === 1 ? 'hunk' : 'hunks'} to review</p>
          <a className="button" href={`#/${org}/reports/${report.id}`}>Open report</a>
        </article>
      ))}
    </>
  );
}

function Detail({ org, id }: { org: Org; id: number }) {
  const [report, setReport] = useState<Report | null>(null);
  const [error, setError] = useState('');
  useEffect(() => {
    let current = true;
    api<Report>(org, `/reports/${id}`).then((r) => current && setReport(r), (e: Error) => current && setError(e.message));
    return () => { current = false; };
  }, [org, id]);
  if (error) return <p className="problem" role="alert">{error}</p>;
  if (!report) return <p className="quiet">Loading…</p>;
  const merged = report.findings.filter((f) => f.onMain);
  return (
    <>
      <a href={`#/${org}/reports`}>All reports</a>
      <h1>{report.mergedHunks} merged {report.mergedHunks === 1 ? 'hunk' : 'hunks'} may be affected</h1>
      <p className="quiet">Source: <span className="mono">{merged[0]?.itemLocator ?? report.advisoryId}</span>. Recall query: {report.durationMs} ms.
        {merged.length < report.mergedHunks && ` Showing the first ${merged.length}.`}</p>
      {(Object.keys(LABELS) as Label[]).map((label) => {
        const findings = merged.filter((f) => f.label === label);
        return findings.length > 0 && (
          <section key={label} className={`group ${label}`}>
            <h2>{LABELS[label].name} <span className="quiet">({findings.length}) {LABELS[label].help}</span></h2>
            {findings.map((f) => <Hunk key={f.hunkId} finding={f} />)}
          </section>
        );
      })}
      <p className="quiet">These labels describe what the agent had read. They do not prove that the source caused the code.</p>
    </>
  );
}

function Hunk({ finding }: { finding: Finding }) {
  return (
    <div className="hunk">
      <div className="row">
        <strong className="mono">{finding.filePath}:{finding.startLine}</strong>
        <span className="quiet">{finding.repo}, commit {finding.sha.slice(0, 7)}, {finding.subject}</span>
      </div>
      {finding.matchedToken && <p>Shared with the source: <code>{finding.matchedToken}</code></p>}
      {finding.matchType === 'NORMALISED' && <p>Matched after hidden characters were removed. Check whether this copy was the clean one.</p>}
      {finding.matchType === 'LOCATOR' && <p>Same address, but the text was different when our agent read it.</p>}
      <pre className="diff">{finding.diff.split('\n').map((line, i) => <div key={i} className={line.startsWith('+') ? 'add' : 'remove'}>{line}</div>)}</pre>
    </div>
  );
}
