import { useCallback, useEffect, useState } from 'react';
import { api, type Advisory, type Audit, type Item, type Org, type Pull, type ReportRow } from './api';
import { Advisories } from './Advisories';
import { Pulls } from './Pulls';
import { Reports } from './Reports';
import { Sources } from './Sources';

const VIEWS = ['sources', 'pulls', 'advisories', 'reports'] as const;
type View = (typeof VIEWS)[number];
const TITLES: Record<View, string> = {
  sources: 'Captured sources', pulls: 'Pull requests', advisories: 'Advisories', reports: 'Recall reports',
};

export interface Data { org: Org; items: Item[]; pulls: Pull[]; advisories: Advisory[]; reports: ReportRow[] }

/** The address holds the organisation, view and open report, so a demo step can be bookmarked. */
function readAddress(): { org: Org; view: View; open: number | null } {
  const [org, view, open] = location.hash.slice(2).split('/');
  return {
    org: org === 'org-b' ? 'org-b' : 'org-a',
    view: VIEWS.includes(view as View) ? (view as View) : 'sources',
    open: open ? Number(open) : null,
  };
}

export function App() {
  const [{ org, view, open }, setAddress] = useState(readAddress);
  const [loaded, setLoaded] = useState<Data | null>(null);
  // Never show one organisation's data under the other's name, not even while switching.
  const data = loaded?.org === org ? loaded : null;
  const [problem, setProblem] = useState('');
  const [audit, setAudit] = useState<Audit | null>(null);

  useEffect(() => {
    const onChange = () => setAddress(readAddress());
    addEventListener('hashchange', onChange);
    return () => removeEventListener('hashchange', onChange);
  }, []);

  const load = useCallback(async (isCurrent: () => boolean = () => true) => {
    try {
      const [items, pulls, advisories, reports] = await Promise.all([
        api<Item[]>(org, '/items'), api<Pull[]>(org, '/pulls'), api<Advisory[]>(org, '/advisories'), api<ReportRow[]>(org, '/reports'),
      ]);
      if (!isCurrent()) return;
      setLoaded({ org, items, pulls, advisories, reports });
      setProblem('');
    } catch (error) {
      if (isCurrent()) setProblem((error as Error).message);
    }
  }, [org]);

  useEffect(() => {
    let current = true;
    setAudit(null);
    void load(() => current);
    const timer = setInterval(() => void load(() => current), 2000);
    return () => { current = false; clearInterval(timer); };
  }, [load]);

  /** Runs an action, then refreshes. Returns an error message, or an empty string. */
  const act = async (path: string, body: unknown) => {
    try {
      await api(org, path, body);
      await load();
      return '';
    } catch (error) {
      return (error as Error).message;
    }
  };

  const runAudit = async () => {
    try {
      setAudit(await api<Audit>(org, '/log/audit', {}));
      await load();
    } catch (error) {
      setProblem((error as Error).message);
    }
  };

  const waiting = data?.advisories.filter((a) => a.status === 'PENDING' && !a.signatures.some((s) => s.orgId === org)).length ?? 0;

  return (
    <div className={`app ${org}`}>
      <header>
        <div className="brand">TraceGuard Recall</div>
        <nav className="orgs" aria-label="Organisation">
          {(['org-a', 'org-b'] as const).map((o) => (
            <a key={o} href={`#/${o}/${view}`} aria-current={o === org ? 'true' : undefined}>{o === 'org-a' ? 'Organisation A' : 'Organisation B'}</a>
          ))}
        </nav>
      </header>
      <nav className="views" aria-label="Views">
        {VIEWS.map((v) => (
          <a key={v} href={`#/${org}/${v}`} aria-current={v === view ? 'page' : undefined}>
            {TITLES[v]}{v === 'advisories' && waiting > 0 && <span className="count">{waiting} to review</span>}
          </a>
        ))}
      </nav>
      <main>
        {problem && <p className="problem" role="alert">Cannot refresh: {problem}</p>}
        {!data ? !problem && <p className="quiet">Loading…</p> : <>
          {view === 'sources' && <Sources items={data.items} act={act} org={org} />}
          {view === 'pulls' && <Pulls pulls={data.pulls} act={act} />}
          {view === 'advisories' && <Advisories advisories={data.advisories} act={act} org={org} audit={audit} runAudit={runAudit} />}
          {view === 'reports' && <Reports reports={data.reports} org={org} open={open} />}
        </>}
      </main>
    </div>
  );
}
