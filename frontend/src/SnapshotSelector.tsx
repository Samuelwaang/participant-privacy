import { useEffect, useState } from 'react';
import { authPost } from './authApi';

type Snapshot = { id: string; measurement: string; declaredParticipants: number; synthetic: boolean; selectable: boolean };
type Published = { releaseId: number; datasetVersion: string; publishedAt: string } | null;
export function SnapshotSelector({ selected, published, disabled, onSessionLost, select }: {
  selected: string; published: Published; disabled: boolean; onSessionLost: () => void; select: (id: string) => Promise<boolean>;
}) {
  const [snapshots, setSnapshots] = useState<Snapshot[]>([]);
  const [candidate, setCandidate] = useState(selected.replace(/^source:/, ''));
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');
  const [validation, setValidation] = useState('');
  const [confirmed, setConfirmed] = useState(false);
  async function check(response: Response) {
    if(response.status === 401 || response.status === 403) { onSessionLost(); throw new Error('Sign in again as an administrator.'); }
    if(!response.ok) { const body = await response.json().catch(() => ({})); throw new Error(body.message || 'Source snapshot request failed. Check the source connection and try again.'); }
    return response;
  }
  async function reload() {
    setLoading(true); setError(''); setValidation(''); setConfirmed(false);
    try { setSnapshots(await (await check(await fetch('/api/admin/snapshots', { credentials:'same-origin', cache:'no-store' }))).json()); }
    catch(cause) { setError(cause instanceof Error ? cause.message : 'Unable to load snapshots.'); }
    finally { setLoading(false); }
  }
  useEffect(() => { void reload(); }, []);
  useEffect(() => { setCandidate(selected.replace(/^source:/, '')); setValidation(''); setConfirmed(false); }, [selected]);
  async function validate() {
    setLoading(true); setError(''); setValidation('');
    try {
      const body = await (await check(await authPost('/api/admin/snapshots/validate', { id:candidate }))).json();
      setValidation(`${body.message} ${body.participants} participants validated.`);
    } catch(cause) { setError(cause instanceof Error ? cause.message : 'Validation failed.'); }
    finally { setLoading(false); }
  }
  const option = snapshots.find(row => row.id === candidate);
  return <section><h2>Source snapshot</h2><dl><dt>Selected for preparation</dt><dd>{selected}</dd><dt>Currently shown to participants</dt><dd>{published ? `${published.datasetVersion} · release #${published.releaseId} · published ${new Date(published.publishedAt).toLocaleString()}` : 'No published comparison yet'}</dd></dl>
    <p>Selection and validation do not spend epsilon. Participants stay on the published snapshot while you prepare a new release.</p>
    <label>Available source snapshots<select value={candidate} disabled={loading || disabled} onChange={e => { setCandidate(e.target.value); setValidation(''); setConfirmed(false); }}>
      {!snapshots.some(row => row.id === candidate) && <option value={candidate}>{candidate || 'Choose a snapshot'} (not listed)</option>}
      {snapshots.map(row => <option key={row.id} value={row.id} disabled={!row.selectable}>{row.id} · {row.measurement} · declared count {row.declaredParticipants}{!row.selectable ? ' · unavailable for this demo measurement' : ''}</option>)}
    </select></label>
    <div className="admin-actions"><button disabled={loading || disabled || !option?.selectable} onClick={() => void validate()}>Validate snapshot</button><button disabled={loading} onClick={() => void reload()}>Refresh snapshots</button></div>
    {error && <p role="alert">{error}</p>}{validation && <p role="status">{validation}</p>}{loading && <p role="status">Checking source…</p>}
    <label className="admin-confirm"><input type="checkbox" checked={confirmed} disabled={loading || disabled} onChange={e => setConfirmed(e.target.checked)} />Use this snapshot for the next release. It will be validated again when selected.</label>
    <button disabled={loading || disabled || !confirmed || !option?.selectable || `source:${candidate}` === selected} onClick={() => { setConfirmed(false); void select(candidate); }}>Select for preparation</button>
    {disabled && <p>Initialize the privacy policy before selecting a snapshot, or wait for the current operation to finish.</p>}
    <p>Only existing snapshots from the connected source database are listed. New snapshots must be supplied through the source-data process; this panel does not copy or modify participant data.</p>
  </section>;
}
