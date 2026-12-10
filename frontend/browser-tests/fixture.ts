import { test as base, expect, type Page } from '@playwright/test';
export type Mode = 'MEAN'|'PERCENTILE'|'BOTH';
export async function syntheticApi(page:Page, mode:Mode='BOTH') {
  const state={role:null as string|null,generated:false,published:false,generations:0,publishes:0,blockPublish:false,unexpected:[] as string[]};
  const measurement={id:'simulated-score',label:'Demo score',units:'points',lowerBound:0,upperBound:100,binBoundaries:[0,50,100],meanEpsilon:1,histogramEpsilon:1,statistics:mode};
  const cost=()=>measurement.statistics==='BOTH'?2:1;
  const release=()=>({id:1,measurement:measurement.id,datasetVersion:'source:test-v1',state:state.published?'PUBLISHED':'DRAFT',cost:cost(),generatedBy:'test-admin',generatedAt:'2026-01-01T12:00:00Z',publishedBy:state.published?'test-admin':null,publishedAt:state.published?'2026-01-02T12:00:00Z':null});
  await page.route('**/*',async route=>{
    const request=route.request();const url=new URL(request.url());
    if(url.origin!=='http://127.0.0.1:5187') {state.unexpected.push(request.url());return route.abort();}
    if(!url.pathname.startsWith('/api/'))return route.continue();
    const path=url.pathname;const method=request.method();
    const send=(body:unknown,status=200)=>route.fulfill({status,json:body});
    if(path==='/api/auth/me')return state.role?send({username:'test-user',role:state.role,mustChangePassword:false}):send({},401);
    if(path==='/api/auth/csrf')return send({headerName:'X-CSRF-TOKEN',token:'synthetic-token'});
    if(method==='POST' && request.headers()['x-csrf-token']!=='synthetic-token')return send({message:'Missing test CSRF token'},403);
    if(path==='/api/auth/login') {state.role=new URLSearchParams(request.postData()??'').get('username')==='test-admin'?'ADMIN':'PARTICIPANT';return route.fulfill({status:204});}
    if(path==='/api/auth/logout') {state.role=null;return route.fulfill({status:204});}
    if(path.startsWith('/api/admin/') && state.role!=='ADMIN')return send({},403);
    if(path==='/api/admin/overview')return send({operator:'test-admin',defaults:{totalEpsilon:6,historicalEpsilon:0},budget:{total:6,spent:state.generated?cost():0,remaining:6-(state.generated?cost():0),unaccountedSummaries:0,releases:state.generated?[release()]:[]}});
    if(path==='/api/admin/measurements')return send({configured:[{measurement,signature:'test-signature',visible:true,selectedVersion:'source:test-v1',published:state.published?{releaseId:1,datasetVersion:'source:test-v1'}:null}],snapshots:[{id:'test-v1',measurement:measurement.id,declaredParticipants:500,synthetic:true,selectable:true}]});
    if(path==='/api/admin/measurement') {Object.assign(measurement,request.postDataJSON().measurement);return send(measurement);}
    if(path==='/api/admin/workflow/review')return send({token:'test-review',expiresAt:'2099-01-01T00:00:00Z',items:[{measurement,datasetVersion:'source:test-v1',participants:500,additionalCost:state.generated?0:cost(),existingState:state.generated?'DRAFT':'NEW'}],additionalCost:state.generated?0:cost(),remainingBefore:6,remainingAfter:6-cost()});
    if(path==='/api/admin/workflow/generate') {state.generations++;state.generated=true;return send({token:'test-review',state:'DRAFT',releaseIds:[1]});}
    if(path==='/api/admin/releases/1/saved')return send({...release(),label:measurement.label,units:measurement.units,statistics:measurement.statistics,lowerBound:0,upperBound:100,binBoundaries:[0,50,100],meanEpsilon:measurement.statistics==='PERCENTILE'?null:1,histogramEpsilon:measurement.statistics==='MEAN'?null:1,visible:true});
    if(path==='/api/admin/releases/1/saved/publish' || path==='/api/admin/workflow/publish') {
      state.publishes++;if(state.blockPublish)return send({message:'Source snapshot changed. Restore the original snapshot.'},409);
      state.published=true;return send({token:'test-review',state:'PUBLISHED',releaseIds:[1]});
    }
    if(path==='/api/comparison/measurements')return send([{id:measurement.id,label:measurement.label,published:state.published}]);
    if(path==='/api/comparison/me')return state.published?send({simulated:true,participantLabel:'test-participant',participantScore:65,protectedPopulationMean:measurement.statistics==='PERCENTILE'?null:58,difference:measurement.statistics==='PERCENTILE'?null:7,summaryId:1,datasetVersion:'source:test-v1',createdAt:'2026-01-01T12:00:00Z',lowerBound:0,upperBound:100,populationSize:500,approximatePercentile:measurement.statistics==='MEAN'?null:72,statistics:measurement.statistics,units:'points',measurementLabel:'Demo score'}):send({message:'No published comparison yet.'},503);
    state.unexpected.push(method+' '+path);return send({message:'Unmocked test endpoint'},501);
  });
  return state;
}
export async function login(page:Page,role:'admin'|'participant') {
  await page.goto(role==='admin'?'/admin':'/');
  await page.getByLabel('Username',{exact:true}).fill('test-'+role);
  await page.getByLabel('Password',{exact:true}).fill('synthetic-password');
  await page.getByRole('button',{name:'Sign in',exact:true}).click();
}
export const test=base;export { expect };
