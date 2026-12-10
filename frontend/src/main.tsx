import { MiniComparisonPlot } from "./MiniComparisonPlot";
import { AdminPanel } from "./AdminPanel";
import { StrictMode, useEffect, useState } from "react";
import { createRoot } from "react-dom/client";
import "./styles.css";
import { AuthGate } from "./AuthGate";

type Comparison = {
  statistics: 'MEAN' | 'PERCENTILE' | 'BOTH';
  simulated: boolean;
  participantLabel: string;
  participantScore: number;
  protectedPopulationMean: number | null;
  difference: number | null;
  summaryId: number;
  datasetVersion: string;
  createdAt: string;
  lowerBound: number;
  upperBound: number;
  populationSize: number;
  approximatePercentile: number | null;
  units: string;
  measurementLabel: string;
};

const number = (value: number) =>
  value.toLocaleString(undefined, { maximumFractionDigits: 1 });

function isComparison(value: unknown): value is Comparison {
  if (typeof value !== "object" || value === null) return false;
  const data = value as Record<string, unknown>;
  const numeric = [
    "participantScore",
    "summaryId",
    "lowerBound",
    "upperBound",
    "populationSize",
  ];
  return (
    data.simulated === true &&
    ['MEAN', 'PERCENTILE', 'BOTH'].includes(data.statistics as string) &&
    (data.statistics === 'PERCENTILE'
      ? data.protectedPopulationMean === null && data.difference === null
      : typeof data.protectedPopulationMean === 'number' && Number.isFinite(data.protectedPopulationMean) && typeof data.difference === 'number' && Number.isFinite(data.difference)) &&
    typeof data.participantLabel === "string" &&
    typeof data.units === "string" &&
    typeof data.measurementLabel === "string" &&
    typeof data.datasetVersion === "string" &&
    typeof data.createdAt === "string" &&
    Number.isFinite(Date.parse(data.createdAt)) &&
    numeric.every(
      (key) => typeof data[key] === "number" && Number.isFinite(data[key]),
    ) &&
    (data.approximatePercentile === null ||
      (typeof data.approximatePercentile === "number" &&
        Number.isFinite(data.approximatePercentile) &&
        data.approximatePercentile >= 0 &&
        data.approximatePercentile <= 100)) &&
    (data.upperBound as number) > (data.lowerBound as number)
  );
}

type MeasurementChoice = { id: string; label: string; published: boolean };
function ParticipantDashboard(controls: { onSessionLost: () => void; onLogout: () => Promise<void> }) {
  const [choices, setChoices] = useState<MeasurementChoice[] | null>(null);
  const [selected, setSelected] = useState('');
  const [error, setError] = useState('');
  const [retry, setRetry] = useState(0);
  useEffect(() => {
    const controller=new AbortController(); let active=true;
    const timeout=window.setTimeout(()=>controller.abort(),12000);
    setError('');
    void fetch('/api/comparison/measurements', { cache:'no-store', signal:controller.signal }).then(async response => {
      if(response.status===401 || response.status===403) { if(active) controls.onSessionLost(); return; }
      if(!response.ok) throw new Error('Unable to load measurements.');
      const data: unknown=await response.json();
      if(!Array.isArray(data) || !data.every(row => typeof row?.id==='string' && typeof row.label==='string' && typeof row.published==='boolean')) throw new Error('Unexpected measurement list.');
      if(active) { setChoices(data); setSelected(data[0]?.id ?? ''); }
    }).catch(()=>{ if(active) setError('Unable to load your measurements. Please try again.'); }).finally(()=>window.clearTimeout(timeout));
    return ()=>{active=false;controller.abort();window.clearTimeout(timeout);};
  },[retry]);
  if(error || !choices || !choices.length) return <main className="participant-page"><div className="participant-topbar"><span className="study-brand">Participant insights</span><button onClick={()=>void controls.onLogout()}>Sign out</button></div><div className="loading-card"><p role={error?'alert':'status'}>{error || (choices ? 'No measurements are available yet. Please check again later.' : 'Loading your measurements…')}</p><button onClick={()=>setRetry(value=>value+1)}>Refresh</button></div></main>;
  return <App key={selected} {...controls} measurement={selected} choices={choices} onChoose={setSelected} />;
}

function App({
  onSessionLost,
  onLogout,
  measurement, choices, onChoose,
}: {
  onSessionLost: () => void;
  onLogout: () => Promise<void>;
  measurement: string; choices: MeasurementChoice[]; onChoose: (id:string) => void;
}) {
  const [data, setData] = useState<Comparison | null>(null);
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(true);
  const [refresh, setRefresh] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    const timeout = window.setTimeout(() => controller.abort(), 12000);
    let active = true;
    setLoading(true);
    setError("");
    async function load() {
      try {
        const response = await fetch(`/api/comparison/me?measurement=${encodeURIComponent(measurement)}`, {
          signal: controller.signal,
          cache: "no-store",
        });
        if (response.status === 401 || response.status === 403) {
          if (active) onSessionLost();
          return;
        }
        if (response.status === 409) {
          setData(null);
          setError(
            "This comparison is currently unavailable. Please contact your study administrator.",
          );
          return;
        }
        if (response.status === 503) {
          if (active) {
            setData(null);
            setError(
              "Your comparison is not available yet. Please try again later.",
            );
          }
          return;
        }
        if (!response.ok)
          throw new Error(`The server returned ${response.status}.`);
        const body: unknown = await response.json();
        if (!isComparison(body))
          throw new Error("The server returned an unexpected comparison.");
        if (active) setData(body);
      } catch {
        if (active) {
          setData(null);
          setError("Unable to load your comparison. Please try again.");
        }
      } finally {
        window.clearTimeout(timeout);
        if (active) setLoading(false);
      }
    }
    void load();
    return () => {
      active = false;
      controller.abort();
      window.clearTimeout(timeout);
    };
  }, [refresh]);

  const roundedDifference = data && data.difference !== null
    ? Math.round(Math.abs(data.difference) * 10) / 10
    : 0;

  return (
    <main className="participant-page">
      <div className="participant-topbar">
        <span className="study-brand">
          <span className="brand-mark" aria-hidden="true">
            ◈
          </span>{" "}
          Participant insights
        </span>
        <button className="sign-out" onClick={() => void onLogout()}>
          Sign out <span aria-hidden="true">↗</span>
        </button>
      </div>
      <header className="page-heading">
        <div>
          <p className="eyebrow">Your study results</p>
          <h1>
            {data ? `${data.measurementLabel} comparison` : "Score comparison"}
          </h1>
        </div>
      </header>
      {choices.length>1 && <label className="measurement-picker">Measurement<select value={measurement} onChange={event=>onChoose(event.target.value)}>{choices.map(choice=><option key={choice.id} value={choice.id}>{choice.label}{choice.published?'':' · awaiting publication'}</option>)}</select></label>}
      <div aria-live="polite" aria-busy={loading}>
        {loading && (
          <div className="loading-card" role="status">
            <span className="loading-dot" aria-hidden="true" />
            Loading your comparison…
          </div>
        )}
        {!loading && error && (
          <div className="error-card" role="alert">
            <p>{error}</p>
            <button onClick={() => setRefresh((value) => value + 1)}>
              Try again
            </button>
          </div>
        )}
        {!loading && data && (
          <section className="metrics" aria-label="Comparison results">
            <article className="metric metric-personal">
              <div className="metric-heading">
                <h2>Your score</h2>
                <span className="metric-tag">Personal</span>
              </div>
              <p className="value">
                {number(data.participantScore)}
                <span> {data.units}</span>
              </p>
              <MiniComparisonPlot lower={data.lowerBound} upper={data.upperBound} label="Your score on the measurement scale" points={[{ label:'Your score', value:data.participantScore }]} />
            </article>
            {data.protectedPopulationMean !== null && data.difference !== null && <><article className="metric">
              <div className="metric-heading">
                <h2>Population average</h2>
                <span className="metric-tag">Protected</span>
              </div>
              <p className="value">
                ≈ {number(data.protectedPopulationMean)}
                <span> {data.units}</span>
              </p>
              <MiniComparisonPlot lower={data.lowerBound} upper={data.upperBound} label="Your score and protected study average" sharedScale points={[{ label:'Your score', value:data.participantScore },{ label:'Study average (approx.)', value:data.protectedPopulationMean, approximate:true }]} />
            </article>
            <article className="metric">
              <h2>Difference from average</h2>
              <p className="value">
                {roundedDifference === 0
                  ? "≈ 0"
                  : `${data.difference > 0 ? "+" : "−"}${number(roundedDifference)}`}
                <span> {data.units}</span>
              </p>
              <MiniComparisonPlot lower={-Math.max(data.upperBound-data.lowerBound,Math.abs(data.difference))} upper={Math.max(data.upperBound-data.lowerBound,Math.abs(data.difference))} centered label="Difference from protected average; zero means equal" points={[{ label:'Below / above average (approx.)', value:data.difference, approximate:true }]} />
            </article>
            </>}
            {data.statistics !== 'MEAN' && <article className="metric">
              <h2>Estimated percentile</h2>
              <p className="value">
                {data.approximatePercentile === null
                  ? "Unavailable"
                  : `≈ ${Math.round(data.approximatePercentile)}`}
                <span>
                  {data.approximatePercentile === null ? "" : " / 100"}
                </span>
              </p>
              {data.approximatePercentile !== null && (
                <MiniComparisonPlot lower={0} upper={100} label="Estimated percentile within study participants" points={[{ label:'Estimated percentile', value:data.approximatePercentile, approximate:true }]} />
              )}
            </article>}
          </section>
        )}
      </div>
    </main>
  );
}

createRoot(document.getElementById("root")!).render(
  <StrictMode>
    <AuthGate
      requiredRole={
        window.location.pathname.replace(/\/$/, "") === "/admin"
          ? "ADMIN"
          : "PARTICIPANT"
      }
    >
      {(controls) =>
        window.location.pathname.replace(/\/$/, "") === "/admin" ? (
          <AdminPanel {...controls} />
        ) : (
          <ParticipantDashboard {...controls} />
        )
      }
    </AuthGate>
  </StrictMode>,
);
