export type Org = 'org-a' | 'org-b';
export type Label = 'POSSIBLY_INFLUENCED' | 'IN_CONTEXT' | 'READ';

export interface Item {
  id: number; kind: string; locator: string; text: string; hiddenChars: number; risk: string | null;
  riskReason: string | null; riskSource: string | null; sessions: number; mergedHunks: number; flagged: boolean;
}
export interface Pull {
  repo: string; number: number; title: string; headSha: string; files: string[]; state: string;
  reasons: string[]; reviewer: string | null; approvalReason: string | null;
}
export interface Advisory {
  bodyHash: string; advisoryId: string; severity: string; issuedBy: string; issuedAt: string;
  status: 'PENDING' | 'VALID' | 'PROOF_FAILED'; threshold: number; sharedBody: string; reportId: number | null;
  signatures: { orgId: string; logIndex: number | null; proofOk: boolean }[];
  localItems: { id: number; kind: string; locator: string; text: string }[];
}
export interface ReportRow {
  id: number; trigger: string; durationMs: number; advisoryId: string; severity: string; status: string;
  issuedBy: string; mergedHunks: number; totalHunks: number;
}
export interface Finding {
  hunkId: number; repo: string; sha: string; subject: string; onMain: boolean; earlierShas: string[]; filePath: string;
  startLine: number; diff: string; label: Label; matchedToken: string | null; matchType: string; itemLocator: string;
}
export interface Report extends ReportRow { findings: Finding[] }
export interface Audit { treeSize: number; root: string; allProofsOk: boolean }

export async function api<T>(org: Org, path: string, body?: unknown): Promise<T> {
  const response = await fetch(`/api/${org}${path}`, body === undefined ? undefined : {
    method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body),
  });
  const answer = await response.json().catch(() => ({}));
  if (!response.ok) throw new Error(answer.error ?? `The server answered ${response.status}`);
  return answer as T;
}
