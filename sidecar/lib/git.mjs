import { execFileSync } from 'node:child_process';

export function git(cwd, args, input) {
  return execFileSync('git', ['-c', 'core.quotePath=false', ...args], {
    cwd, input, encoding: 'utf8', maxBuffer: 256 * 1024 * 1024, stdio: ['pipe', 'pipe', 'pipe'],
  });
}

export const repoRoot = (cwd) => git(cwd, ['rev-parse', '--show-toplevel']).trim();

/** "owner/name" from the origin remote, or null. */
export function githubName(cwd) {
  try {
    const url = git(cwd, ['remote', 'get-url', 'origin']).trim();
    return url.match(/github\.com[/:]([\w.-]+\/[\w.-]+?)(\.git)?$/)?.[1] ?? null;
  } catch {
    return null;
  }
}

/** Reads a unified diff into hunks. Counting lines keeps "--- x" inside a hunk from looking like a header. */
export function parseDiff(text) {
  const hunks = [];
  let oldPath = null, path = null, current = null, oldLeft = 0, newLeft = 0;
  for (const line of text.split('\n')) {
    if (current && (oldLeft > 0 || newLeft > 0)) {
      if (line.startsWith('-')) { current.lines.push(line); oldLeft--; continue; }
      if (line.startsWith('+')) { current.lines.push(line); newLeft--; continue; }
      if (line.startsWith('\\')) continue;
      if (line.startsWith(' ')) { oldLeft--; newLeft--; continue; }
    }
    const header = line.match(/^@@ -(\d+)(?:,(\d+))? \+(\d+)(?:,(\d+))? @@/);
    if (header) {
      oldLeft = Number(header[2] ?? 1);
      newLeft = Number(header[4] ?? 1);
      current = { filePath: path ?? oldPath, startLine: Math.max(1, Number(header[3])), lines: [] };
      hunks.push(current);
    } else if (line.startsWith('diff --git ')) {
      oldPath = path = current = null;
    } else if (line.startsWith('--- ')) {
      oldPath = cleanPath(line.slice(4));
    } else if (line.startsWith('+++ ')) {
      path = cleanPath(line.slice(4));
    }
  }
  return hunks.filter((h) => h.filePath && h.lines.length > 0);
}

function cleanPath(raw) {
  const path = raw.replace(/\t$/, '').replace(/^"(.*)"$/, '$1');
  return path === '/dev/null' ? null : path.replace(/^[ab]\//, '');
}

export function readCommit(cwd, sha) {
  const diff = git(cwd, ['show', '--format=', '--first-parent', '-m', '--no-color', '--no-ext-diff', '--no-textconv',
    '--src-prefix=a/', '--dst-prefix=b/', '--unified=0', '-M', sha]);
  const full = git(cwd, ['show', '--format=', '--first-parent', '-m', '--no-color', '--no-ext-diff', sha]);
  const patchId = full.trim() ? git(cwd, ['patch-id', '--stable'], full).split(' ')[0].trim() || null : null;
  const subject = git(cwd, ['show', '-s', '--format=%s', sha]).trim();
  return { sha, patchId, subject, hunks: parseDiff(diff) };
}
