import { useState, type FormEvent } from 'react';

export type Measurement = {
  statistics?: 'MEAN' | 'PERCENTILE' | 'BOTH';
  id: string; label: string; units: string; lowerBound: number; upperBound: number;
  binBoundaries: number[]; meanEpsilon: number; histogramEpsilon: number;
};
type Props = { measurement: Measurement; signature: string; disabled: boolean;
  save: (body: object) => Promise<boolean> };

export function MeasurementEditor({ measurement, signature, disabled, save }: Props) {
  const [editing, setEditing] = useState(false);
  const [form, setForm] = useState({ statistics: measurement.statistics ?? 'BOTH', label: measurement.label, units: measurement.units,
    lowerBound: String(measurement.lowerBound), upperBound: String(measurement.upperBound),
    boundaries: measurement.binBoundaries.join(', '), meanEpsilon: String(measurement.meanEpsilon),
    histogramEpsilon: String(measurement.histogramEpsilon) });
  const [error, setError] = useState('');
  const [confirmed, setConfirmed] = useState(false);
  function field(name: keyof typeof form, value: string) { setForm(old => ({ ...old, [name]: value })); setConfirmed(false); }
  async function submit(event: FormEvent) {
    event.preventDefault(); setError('');
    const edges = form.statistics === 'MEAN' ? [form.lowerBound, form.upperBound] : form.boundaries.split(',').map(value => value.trim());
    const boundaries = edges.map(Number);
    if (edges.some(value => value === '') || boundaries.length < 2 || boundaries.some((value, i) => !Number.isFinite(value) || (i > 0 && value <= boundaries[i-1]))
      || boundaries[0] !== Number(form.lowerBound) || boundaries.at(-1) !== Number(form.upperBound)) {
      setError('Enter increasing, comma-separated boundaries that start at the lower bound and end at the upper bound.'); return;
    }
    if (!confirmed) return;
    const success = await save({ expectedSignature: signature, measurement: { ...measurement,
      statistics: form.statistics, label: form.label.trim(), units: form.units.trim(), lowerBound: Number(form.lowerBound), upperBound: Number(form.upperBound),
      binBoundaries: boundaries, meanEpsilon: Number(form.meanEpsilon), histogramEpsilon: Number(form.histogramEpsilon) } });
    if (success) setEditing(false);
  }
  if (!editing) return <button disabled={disabled} onClick={() => setEditing(true)}>Edit future release settings</button>;
  return <form onSubmit={event => void submit(event)} className="measurement-editor">
    <h3>Settings for future releases</h3>
    <p>Use study-defined bounds and bins. Do not select them by inspecting private participant values. Saving settings does not create a release or spend epsilon.</p>
    <label>Statistics to release<select value={form.statistics} onChange={e => field('statistics', e.target.value)}><option value="BOTH">Mean and percentile</option><option value="MEAN">Mean only</option><option value="PERCENTILE">Percentile only</option></select></label>
    <div className="admin-fields">
      <label>Display name<input required maxLength={120} value={form.label} onChange={e => field('label', e.target.value)} /></label>
      <label>Units<input required maxLength={64} value={form.units} onChange={e => field('units', e.target.value)} /></label>
      <label>Lower bound<input required type="number" step="any" value={form.lowerBound} onChange={e => field('lowerBound', e.target.value)} /></label>
      <label>Upper bound<input required type="number" step="any" value={form.upperBound} onChange={e => field('upperBound', e.target.value)} /></label>
      <label hidden={form.statistics === 'PERCENTILE'}>Mean epsilon<input disabled={form.statistics === 'PERCENTILE'} required type="number" min="0.000001" max="1000000" step="0.000001" value={form.meanEpsilon} onChange={e => field('meanEpsilon', e.target.value)} /></label>
      <label hidden={form.statistics === 'MEAN'}>Whole histogram epsilon<input disabled={form.statistics === 'MEAN'} required type="number" min="0.000001" max="1000000" step="0.000001" value={form.histogramEpsilon} onChange={e => field('histogramEpsilon', e.target.value)} /></label>
    </div>
    <label hidden={form.statistics === 'MEAN'}>Histogram boundaries<textarea disabled={form.statistics === 'MEAN'} required rows={3} maxLength={3500} value={form.boundaries} onChange={e => field('boundaries', e.target.value)} /></label>
    <p>Combined cost of a new release: {(form.statistics === 'PERCENTILE' ? 0 : Number(form.meanEpsilon)) + (form.statistics === 'MEAN' ? 0 : Number(form.histogramEpsilon))} ε.</p>
    <label className="admin-confirm"><input type="checkbox" checked={confirmed} onChange={e => setConfirmed(e.target.checked)} />I have reviewed these demo settings. Existing releases stay unchanged; this cannot regenerate a release for the same snapshot.</label>
    {error && <p role="alert">{error}</p>}
    <div className="admin-actions"><button disabled={disabled || !confirmed} type="submit">Save settings</button><button disabled={disabled} type="button" onClick={() => setEditing(false)}>Cancel</button></div>
  </form>;
}
