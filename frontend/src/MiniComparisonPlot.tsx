type Point = { label: string; value: number; approximate?: boolean };
type Props = { lower: number; upper: number; points: Point[]; centered?: boolean; sharedScale?: boolean; label: string };
const format = (value: number) => value.toLocaleString(undefined, { maximumFractionDigits: 1 });

/** Plots only saved comparison values, never an invented distribution or trend. */
export function MiniComparisonPlot({ lower, upper, points, centered = false, sharedScale = false, label }: Props) {
  // Extend the display if a raw score or noisy mean falls outside the clipping bounds.
  const min = Math.min(lower, ...points.map(point => point.value));
  const max = Math.max(upper, ...points.map(point => point.value));
  const position = (value: number) => 16 + ((value - min) / (max - min || 1)) * 288;
  const height = sharedScale ? 72 : points.length * 46 + 26;
  return <figure className="mini-comparison-plot" aria-label={label}>
    <svg viewBox={`0 0 320 ${height}`} role="img" aria-label={`${label}. ${points.map(p => `${p.label}: ${p.approximate ? 'approximately ' : ''}${format(p.value)}`).join('. ')}. Display range ${format(min)} to ${format(max)}.`}>
      {points.map((point, index) => {
        const y = sharedScale ? 30 : 30 + index * 46;
        const x = position(point.value);
        const start = centered ? position(0) : 16;
        return <g key={point.label}>
          {!sharedScale && <text x="16" y={y - 13} className="plot-label">{point.label}</text>}
          {(!sharedScale || index === 0) && <line x1="16" x2="304" y1={y} y2={y} className="plot-track" />}
          {!sharedScale && <line x1={start} x2={x} y1={y} y2={y} className="plot-fill" />}
          {centered && <line x1={start} x2={start} y1={y-7} y2={y+7} className="plot-zero" />}
          {sharedScale && point.approximate ? <line x1={x} x2={x} y1={y-13} y2={y+13} className="plot-reference" /> : point.approximate ? <path d={`M ${x} ${y-6} l 6 6 l -6 6 l -6 -6 Z`} className="plot-point" /> : <circle cx={x} cy={y} r="5" className="plot-point" />}
        </g>;
      })}
      <text x="16" y={height-4} className="plot-tick">{format(min)}</text>
      {centered && <text x={position(0)} y={height-4} textAnchor="middle" className="plot-tick">0</text>}
      <text x="304" y={height-4} textAnchor="end" className="plot-tick">{format(max)}</text>
    </svg>
    {sharedScale && <figcaption className="plot-legend">{points.map(point => <span key={point.label}><i aria-hidden="true" className={point.approximate ? 'legend-line' : 'legend-dot'} />{point.label}</span>)}</figcaption>}
  </figure>;
}
