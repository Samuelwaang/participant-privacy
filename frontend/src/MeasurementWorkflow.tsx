import { useEffect, useRef, useState } from 'react';
import { authPost } from './authApi';
import { MeasurementEditor, type Measurement } from './MeasurementEditor';

type Configured = { measurement: Measurement; signature: string; visible: boolean; selectedVersion: string | null; published: { releaseId: number; datasetVersion: string } | null };
type Snapshot = { id: string; measurement: string; declaredParticipants: number; selectable: boolean; synthetic: boolean };
type Catalog = { configured: Configured[]; snapshots: Snapshot[] };
type Plan = { token: string; expiresAt: string; items: { measurement: Measurement; datasetVersion: string; participants: number; additionalCost: number; existingState: string }[]; additionalCost: number; remainingBefore: number; remainingAfter: number };
type Result = { token: string; state: string; releaseIds: number[] };
const statisticsLabel = (m: Measurement) => m.statistics === 'MEAN' ? 'Mean only' : m.statistics === 'PERCENTILE' ? 'Percentile only' : 'Mean and percentile';
const statisticCost = (m: Measurement) => [m.statistics !== 'PERCENTILE' ? `mean ${m.meanEpsilon} ε` : '', m.statistics !== 'MEAN' ? `histogram ${m.histogramEpsilon} ε` : ''].filter(Boolean).join(' + ');
const epsilon = (n: number) => n.toLocaleString(undefined, { maximumFractionDigits: 6 });

export function MeasurementWorkflow({ ready, blockedReason, onChanged, onSessionLost }: {
  ready: boolean; blockedReason: string; onChanged: () => Promise<void>; onSessionLost: () => void;
}) {
  const [step, setStep] = useState(1);
  const [catalog, setCatalog] = useState<Catalog | null>(null);
  const [included, setIncluded] = useState<string[]>([]);
  const [pending, setPending] = useState<Record<string,string>>({});
  const [activeMeasurement, setActiveMeasurement] = useState('');
  const [plan, setPlan] = useState<Plan | null>(null);
  const [result, setResult] = useState<Result | null>(null);
  const [confirmed, setConfirmed] = useState(false);
  const [publishConfirmed, setPublishConfirmed] = useState(false);
  const [progress, setProgress] = useState('');
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const inFlight = useRef(false);
  const busy = progress !== '';
  async function check(response: Response) {
    if(response.status === 401 || response.status === 403) { onSessionLost(); throw new Error('Administrator access ended. Sign in again.'); }
    if(!response.ok) { const body = await response.json().catch(() => ({})); throw new Error(body.message || 'Unable to complete this step. Check the source connection, refresh, and try again.'); }
    return response;
  }
  async function load() {
    const next: Catalog = await (await check(await fetch('/api/admin/measurements', { cache:'no-store', credentials:'same-origin' }))).json();
    setCatalog(next);
    return next;
  }
  async function run(label: string, task: () => Promise<void>) {
    if(inFlight.current) return false;
    inFlight.current = true; setProgress(label); setError(''); setNotice('');
    try { await task(); return true; }
    catch(cause) { setError(cause instanceof Error ? cause.message : 'Connection failed. Retry this step; saved drafts are reused.'); return false; }
    finally { inFlight.current = false; setProgress(''); }
  }
  useEffect(() => { void run('Loading measurements…', async () => { const next=await load(); setIncluded(next.configured.filter(row => row.visible).map(row => row.measurement.id)); }); }, []);
  async function post(path: string, body: object) { return check(await authPost('/api/admin/' + path, body)); }
  async function saveSettings(body: object) {
    return run('Saving measurement settings…', async () => { await post('measurement', body); await load(); setNotice('Settings saved. Existing release results are unchanged.'); await onChanged(); });
  }
  const locked = busy || plan !== null;
  const candidates = [...new Set(catalog?.snapshots.filter(row => row.synthetic && row.selectable && !catalog.configured.some(c => c.measurement.id === row.measurement)).map(row => row.measurement) ?? [])];
  const measurementIds = [...(catalog?.configured.map(row => row.measurement.id) ?? []), ...candidates];
  const selectedMeasurement = measurementIds.includes(activeMeasurement) ? activeMeasurement : measurementIds[0] ?? '';
  const measurementLabel = (id: string) => catalog?.configured.find(row => row.measurement.id === id)?.measurement.label ?? id;
  const missing = included.filter(id => !catalog?.configured.find(row => row.measurement.id === id)?.selectedVersion);
  const selectionReady = ready && included.length > 0 && missing.length === 0 && Object.keys(pending).length === 0;
  const canVisit = (target: number) => target === 1 || (target === 2 && (selectionReady || !!plan)) || (target === 3 && !!plan) || (target === 4 && !!plan && confirmed) || (target === 5 && !!result);
  function startAgain() { setPlan(null); setResult(null); setConfirmed(false); setPublishConfirmed(false); setStep(1); setNotice('Selection unlocked. Saved drafts and privacy spending remain unchanged. Validate again after editing.'); }
  return <section className="workflow-section workflow-wizard"><h2>Prepare a release</h2>
    <p>Choose measurements, review the cost, then generate and publish.</p>
    <nav aria-label="Release steps"><ol className="workflow-steps">{['Select data','Validate','Review','Generate','Publish'].map((label,index) => <li key={label} className={step === index+1 ? 'reached' : ''}><button type="button" aria-current={step === index+1 ? 'step' : undefined} disabled={busy || !canVisit(index+1)} onClick={() => setStep(index+1)}><span>{index+1}</span>{label}</button></li>)}</ol></nav>
    <p className="workflow-step-count">Step {step} of 5</p>
    {error && <p role="alert" className="workflow-error">{error}</p>}{notice && <p role="status">{notice}</p>}{busy && <p role="status" aria-live="polite">{progress}</p>}
    {!ready && <p className="workflow-error">{blockedReason}</p>}
    <div hidden={step !== 1}>
    {plan && <p>This selection belongs to a saved review. <button disabled={busy} onClick={startAgain}>Edit selection and review again</button></p>}
    <button disabled={busy || plan !== null} onClick={() => void run('Refreshing measurements…', async () => { await load(); await onChanged(); })}>Refresh measurements</button>
    <p>Choose what participants can see separately from what you include in this release. Hiding a measurement does not erase its releases or refund privacy spending.</p>
    <label>Measurement to manage<select value={selectedMeasurement} disabled={busy || !measurementIds.length} onChange={e => setActiveMeasurement(e.target.value)}>
      {!measurementIds.length && <option value="">No measurements available</option>}
      {measurementIds.map(id => <option key={id} value={id}>{measurementLabel(id)}{candidates.includes(id) ? ' — needs setup' : included.includes(id) ? ' — included in release' : ''}</option>)}
    </select></label>
    <p>Switch measurements here to configure each one. Switching does not change which measurements are included.</p>
    <p><strong>Included in this release ({included.length}):</strong> {included.length ? included.map(measurementLabel).join(', ') : 'None selected'}</p>
    {catalog?.configured.map(row => <article hidden={selectedMeasurement !== row.measurement.id} className="measurement-management" key={row.measurement.id}>
      <header><h3>{row.measurement.label}</h3><span>{row.measurement.id}</span></header>
      <p><strong>Saved settings:</strong> {row.measurement.lowerBound}–{row.measurement.upperBound} {row.measurement.units}; {statisticsLabel(row.measurement)} · {statisticCost(row.measurement)}.</p>
      <p><strong>Currently published:</strong> {row.published ? `${row.published.datasetVersion} · release #${row.published.releaseId}` : 'No published comparison'}</p>
      <label className="admin-confirm"><input type="checkbox" checked={row.visible} disabled={locked || !ready} onChange={e => { const visible=e.target.checked; void run('Updating participant visibility…', async () => { await post('measurements/visibility', { measurement:row.measurement.id, visible, expectedSignature:row.signature }); await load(); setNotice('Participant visibility updated. Participants see the change after reloading.'); }); }} />Show this measurement to participants (results require publication)</label>
      <MeasurementEditor key={row.signature} measurement={row.measurement} signature={row.signature} disabled={locked || !ready} save={saveSettings} />
      <label>Snapshot for preparation<select disabled={locked || !ready} value={pending[row.measurement.id] ?? row.selectedVersion?.replace(/^source:/, '') ?? ''} onChange={e => setPending(old => ({ ...old, [row.measurement.id]:e.target.value }))}>
        <option value="">Choose a source snapshot</option>{catalog.snapshots.filter(s => s.measurement === row.measurement.id).map(s => <option key={s.id} value={s.id} disabled={!s.selectable}>{s.id} · declared count {s.declaredParticipants}{!s.selectable ? ' · unavailable' : ''}</option>)}
      </select></label>
      <button className={!locked && ready && pending[row.measurement.id] ? "action-needed" : undefined} disabled={locked || !ready || !pending[row.measurement.id]} onClick={() => void run('Validating and selecting snapshot…', async () => { await post('snapshots/select', { measurement:row.measurement.id, id:pending[row.measurement.id], expectedVersion:row.selectedVersion }); await load(); setPending(old => { const next={...old}; delete next[row.measurement.id]; return next; }); setNotice('Snapshot selected for preparation. The published comparison is unchanged.'); await onChanged(); })}>Use snapshot</button>
      <p>Selected: {row.selectedVersion ?? 'None — choose a snapshot above'}</p>
      <label className="admin-confirm"><input type="checkbox" checked={included.includes(row.measurement.id)} disabled={locked} onChange={e => setIncluded(old => e.target.checked ? [...old,row.measurement.id] : old.filter(id => id !== row.measurement.id))} />Include in the next release review</label>
    </article>)}
    {candidates.map(id => <div hidden={selectedMeasurement !== id} className="measurement-management" key={id}><h3>Set up {id}</h3><p>These starting values are illustrative demo settings. Review and save them before including this measurement in a release.</p>
      <MeasurementEditor measurement={{ id, label:id, units:'demo points', lowerBound:0, upperBound:100, binBoundaries:[0,20,40,60,80,100], meanEpsilon:1, histogramEpsilon:1 }} signature="" disabled={locked || !ready} save={saveSettings} />
    </div>)}
    {Object.keys(pending).length > 0 && <p>Save pending snapshot choices with Use snapshot for: {Object.keys(pending).map(measurementLabel).join(', ')}.</p>}
    </div>
    {step === 2 && <div className="workflow-review"><h3>Validate selected data</h3><p>Check the selected snapshots before reviewing settings and privacy cost. Validation spends no epsilon.</p>
      <ul>{included.map(id => { const row=catalog?.configured.find(c => c.measurement.id === id); return <li key={id}>{row?.measurement.label ?? id} — {row?.selectedVersion ?? 'No snapshot selected'}</li>; })}</ul>
      {plan ? <p>Validation completed for this review. Continue to review its settings and cost.</p> : <><p>{!included.length ? 'Go back and select at least one measurement.' : missing.length ? 'Go back and choose a snapshot for every included measurement.' : 'Ready to validate.'}</p><button className={!busy && selectionReady ? "action-needed" : undefined} disabled={busy || !selectionReady} onClick={() => void run('Validating selected snapshots…', async () => { const next: Plan = await (await post('workflow/review', { measurements:included })).json(); setPlan(next); setConfirmed(false); setStep(3); })}>Validate and review cost</button></>}
    </div>}
    {step === 3 && plan && <div className="workflow-review"><h3>Review settings and combined cost</h3>
      {plan.items.map(item => <div key={item.measurement.id} className="review-item"><h4>{item.measurement.label}</h4><p>{item.datasetVersion} · {item.participants} participants</p><p>Bounds: {item.measurement.lowerBound}–{item.measurement.upperBound} {item.measurement.units}. {item.measurement.statistics !== 'MEAN' && <>Bins: {item.measurement.binBoundaries.join(', ')}.</>}</p><p>{statisticsLabel(item.measurement)} · {statisticCost(item.measurement)}.</p><p>{item.existingState === 'NEW' ? 'New draft' : `Reuse existing ${item.existingState.toLowerCase()}`} · additional charge: {epsilon(item.additionalCost)} ε</p></div>)}
      <p><strong>Combined additional cost: {epsilon(plan.additionalCost)} ε</strong></p><p>At review time, remaining: {epsilon(plan.remainingBefore)} ε before → {epsilon(plan.remainingAfter)} ε after. Availability is rechecked when generating.</p>
      {!result && <p>Review expires {new Date(plan.expiresAt).toLocaleString()}. No new results have been generated by this review.</p>}
      <label className="admin-confirm"><input type="checkbox" checked={confirmed} disabled={busy || !!result} onChange={e => setConfirmed(e.target.checked)} />I have reviewed every snapshot, measurement setting and the combined cost.</label>
    </div>}
    {step === 4 && plan && <div className="workflow-review"><h3>Generate protected results</h3>
      <p>Additional cost: <strong>{epsilon(plan.additionalCost)} ε</strong>. New results are saved as drafts before publication.</p>
      {!result && <button className={!busy && confirmed ? "action-needed" : undefined} disabled={busy || !confirmed} onClick={() => void run('Generating and saving all reviewed drafts…', async () => { setResult(await (await post('workflow/generate', { token:plan.token })).json()); setStep(5); await onChanged(); await load(); })}>Generate reviewed drafts</button>}
      {result && <p>Generation completed. Saved results are reused; navigating between steps does not generate more noise.</p>}
    </div>}
    {step === 5 && plan && result && <div className="workflow-review"><h3>{result.state === 'PUBLISHED' ? 'Release published' : 'Publish saved drafts'}</h3>
      {result && <p><strong>{result.state === 'PUBLISHED' ? 'Published' : 'Generated drafts'}:</strong> {result.releaseIds.map(id => `#${id}`).join(', ')}</p>}
      {result?.state === 'DRAFT' && <><p>New drafts are saved, but participants still see previously published results. Publishing spends no additional epsilon.</p><label className="admin-confirm"><input type="checkbox" disabled={busy} checked={publishConfirmed} onChange={e => setPublishConfirmed(e.target.checked)} />Publish these reviewed releases for participant comparisons.</label><button className={!busy && publishConfirmed ? "action-needed" : undefined} disabled={busy || !publishConfirmed} onClick={() => void run('Publishing all reviewed releases…', async () => { setResult(await (await post('workflow/publish', { token:plan.token })).json()); await onChanged(); await load(); setNotice('Publication completed. Enabled measurements are available to participants.'); })}>Publish reviewed releases</button></>}
      {result.state === 'PUBLISHED' && <button disabled={busy} onClick={startAgain}>Start another release</button>}
      <p>If this page is reloaded, review the same snapshots again to recover their saved drafts without another charge. Never rename unchanged source data just to obtain new noise.</p>
    </div>}
    <footer className="workflow-navigation"><button type="button" disabled={busy || step === 1} onClick={() => setStep(step-1)}>Back</button><span>{['Select measurements and snapshots','Validate source data','Review settings and cost','Save protected results','Publish to participants'][step-1]}</span><button type="button" disabled={busy || step === 5 || !canVisit(step+1)} onClick={() => setStep(step+1)}>Next</button></footer>
  </section>;
}
