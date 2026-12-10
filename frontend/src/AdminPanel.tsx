import { SavedDrafts } from './SavedDrafts';
import { useEffect, useRef, useState, type FormEvent } from 'react';
import { authPost } from './authApi';
import { ParticipantAccounts } from './ParticipantAccounts';
import { MeasurementWorkflow } from './MeasurementWorkflow';
import './admin.css';
type Release = { id:number; measurement:string; datasetVersion:string; state:string; cost:number; generatedBy:string; generatedAt:string; publishedBy:string|null; publishedAt:string|null };
type Overview = { operator:string; defaults:{ totalEpsilon:number; historicalEpsilon:number }; budget:null|{ total:number; spent:number; remaining:number; unaccountedSummaries:number; releases:Release[] } };
export function AdminPanel({ onSessionLost, onLogout }: { onSessionLost:()=>void; onLogout:()=>Promise<void> }) {
  const [data,setData]=useState<Overview|null>(null);
  const [error,setError]=useState(''); const [notice,setNotice]=useState(''); const [busy,setBusy]=useState(false);
  const [total,setTotal]=useState('');const [historical,setHistorical]=useState('');const [confirmed,setConfirmed]=useState(false);
  const inFlight=useRef(false);
  async function check(response:Response) {
    if(response.status===401 || response.status===403) { onSessionLost();throw new Error('Your administrator session ended.'); }
    if(!response.ok) { const body=await response.json().catch(()=>({}));throw new Error(body.message || 'Unable to load administration. Check the server and try again.'); }
    return response;
  }
  async function refresh() {
    const next:Overview=await (await check(await fetch('/api/admin/overview',{cache:'no-store',credentials:'same-origin'}))).json();
    setData(next);setTotal(String(next.defaults.totalEpsilon));setHistorical(String(next.defaults.historicalEpsilon));
  }
  useEffect(()=>{ void refresh().catch(cause=>setError(cause.message)); },[]);
  async function mutate(path:string,body:object,message:string) {
    if(inFlight.current)return;inFlight.current=true;setBusy(true);setError('');
    try { await check(await authPost('/api/admin/'+path,body));setNotice(message);setConfirmed(false);await refresh(); }
    catch(cause){setError(cause instanceof Error?cause.message:'Unable to connect.');}
    finally{inFlight.current=false;setBusy(false);}
  }
  function initialise(event:FormEvent){event.preventDefault();if(confirmed)void mutate('policy',{totalEpsilon:Number(total),historicalEpsilon:Number(historical)},'Policy initialized. The allowance is fixed.');}
  const ready=!!data?.budget && !data.budget.unaccountedSummaries;
  return <main className="admin-page"><header className="admin-heading"><div><h1>Study administration</h1><p>Manage participant access, measurements and protected releases.</p></div><button disabled={busy} onClick={()=>void onLogout()}>Sign out</button></header>
    <p className="admin-demo">Synthetic data · Illustrative privacy policy, not approved for real participant data.</p>
    {error && <p role="alert">{error}</p>}{notice && <p role="status">{notice}</p>}
    <button disabled={busy} onClick={()=>void refresh().catch(cause=>setError(cause.message))}>Refresh budget and history</button>
    <ParticipantAccounts onSessionLost={onSessionLost}/>
    {data ? <><section><h2>Shared privacy budget</h2>{data.budget ? <><div className="admin-budget"><p>Total<strong>{data.budget.total} ε</strong></p><p>Spent<strong>{data.budget.spent} ε</strong></p><p>Remaining<strong>{data.budget.remaining} ε</strong></p></div><p>Every measurement uses this shared allowance. Generation spends budget; publication and visibility changes do not.</p>
      {data.budget.unaccountedSummaries>0 && <><p>{data.budget.unaccountedSummaries} existing summaries need ledger entries before generation.</p><button disabled={busy} onClick={()=>{if(window.confirm('Record existing releases and charge their saved epsilon costs?'))void mutate('releases/adopt-legacy',{},'Existing releases recorded.');}}>Record existing releases</button></>}
    </>:<form onSubmit={initialise}><p>Set the initial allowance once. Historical spending covers prior disclosures not already represented by saved releases.</p><label>Total epsilon<input required type="number" min="0.000001" max="1000000" step="0.000001" value={total} onChange={e=>setTotal(e.target.value)}/></label><label>Historical epsilon<input required type="number" min="0" max={total} step="0.000001" value={historical} onChange={e=>setHistorical(e.target.value)}/></label><label className="admin-confirm"><input type="checkbox" checked={confirmed} onChange={e=>setConfirmed(e.target.checked)}/>I have reviewed this demo policy and its fixed allowance.</label><button disabled={busy || !confirmed}>Initialize policy</button></form>}</section>
    <MeasurementWorkflow ready={ready && !busy} blockedReason={!data.budget?'Initialize the shared privacy policy above to begin.':data.budget.unaccountedSummaries?'Record the unaccounted existing releases above before continuing.':'Wait for the current administration operation to finish.'} onChanged={refresh} onSessionLost={onSessionLost}/>
    <SavedDrafts releases={data.budget?.releases ?? []} onChanged={refresh} onSessionLost={onSessionLost}/>
    <section><h2>Release history</h2>{!data.budget?.releases.length?<p>No generated releases yet.</p>:<div className="admin-table"><table><thead><tr><th>Release</th><th>Measurement / snapshot</th><th>State</th><th>Recorded cost</th><th>Activity</th></tr></thead><tbody>{data.budget.releases.map(r=><tr key={r.id}><td>#{r.id}</td><td>{r.measurement}<br/>{r.datasetVersion}</td><td>{r.state==='DRAFT'?'Generated draft':'Published (see current snapshot above)'}</td><td>{r.cost} ε</td><td>Generated by {r.generatedBy}<br/>{new Date(r.generatedAt).toLocaleString()}{r.publishedAt && <><br/>Published by {r.publishedBy}<br/>{new Date(r.publishedAt).toLocaleString()}</>}</td></tr>)}</tbody></table></div>}</section><p>Signed in as {data.operator}.</p></>:<p role="status">Loading administration…</p>}
  </main>;
}
