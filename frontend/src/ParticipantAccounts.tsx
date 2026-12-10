import { useEffect, useState, type FormEvent } from 'react';
import { authPost } from './authApi';

type Account = { id: number; username: string; participantId: string; enabled: boolean; status: string; temporaryPasswordExpiresAt: string | null; version: number };
type Page = { accounts: Account[]; page: number; totalPages: number; totalAccounts: number };
type Issued = { account: Account; temporaryPassword: string };
const statusLabels: Record<string,string> = { ACTIVE: 'Active', DISABLED: 'Disabled', PASSWORD_CHANGE_REQUIRED: 'Password change required', TEMPORARY_PASSWORD_EXPIRED: 'Temporary password expired' };

export function ParticipantAccounts({ onSessionLost }: { onSessionLost: () => void }) {
  const [open, setOpen] = useState(false);
  return <section className="participant-accounts"><div className="admin-heading"><div><h2>Participant accounts</h2><p>Create logins and manage participant access.</p></div><button onClick={() => setOpen(value => !value)} aria-expanded={open}>{open ? 'Close account management' : 'Manage accounts'}</button></div>
    {open && <AccountManager onSessionLost={onSessionLost} />}
  </section>;
}
function AccountManager({ onSessionLost }: { onSessionLost: () => void }) {
  const [data, setData] = useState<Page | null>(null);
  const [query, setQuery] = useState('');
  const [search, setSearch] = useState('');
  const [page, setPage] = useState(0);
  const [username, setUsername] = useState('');
  const [participantId, setParticipantId] = useState('');
  const [mappingConfirmed, setMappingConfirmed] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [issued, setIssued] = useState<Issued | null>(null);
  const [showPassword, setShowPassword] = useState(false);
  const [copied, setCopied] = useState(false);

  async function check(response: Response) {
    if (response.status === 401 || response.status === 403) { onSessionLost(); throw new Error('Your administrator session ended. Sign in again.'); }
    if (!response.ok) {
      const body = await response.json().catch(() => ({}));
      throw new Error(typeof body.message === 'string' ? body.message : response.status === 404 ? 'Participant account not found. Refresh the list.' : 'Unable to complete the request. Refresh before trying again.');
    }
    return response;
  }
  async function load(currentSearch = search, currentPage = page) {
    const response = await check(await fetch(`/api/admin/accounts?search=${encodeURIComponent(currentSearch)}&page=${currentPage}`, { cache: 'no-store', credentials: 'same-origin' }));
    setData(await response.json());
  }
  useEffect(() => { let active = true; setBusy(true);
    load().catch(cause => { if(active) setError(cause.message); }).finally(() => { if(active) setBusy(false); });
    return () => { active = false; };
  }, [search, page]);
  useEffect(() => { if(!issued) return; const timer = window.setTimeout(() => { setIssued(null); setShowPassword(false); }, 5 * 60 * 1000); return () => window.clearTimeout(timer); }, [issued]);

  async function mutate(path: string, body: object, returnsPassword: boolean, message: string) {
    setBusy(true); setError(''); setNotice(''); setIssued(null); setShowPassword(false); setCopied(false);
    try {
      const response = await check(await authPost('/api/admin/accounts' + path, body));
      if (returnsPassword) setIssued(await response.json());
      setNotice(message);
      if (path === '') { setUsername(''); setParticipantId(''); setMappingConfirmed(false); }
      try { await load(); } catch { setError('The account change succeeded, but the list could not refresh. Use Refresh accounts.'); }
    } catch (cause) { setError(cause instanceof Error ? cause.message : 'Unable to connect. Refresh before retrying.'); }
    finally { setBusy(false); }
  }
  function create(event: FormEvent) {
    event.preventDefault(); if(!mappingConfirmed) return;
    void mutate('', { username: username.trim(), participantId: participantId.trim() }, true, 'Participant account created. Deliver the temporary password through your approved channel.');
  }
  function act(account: Account, action: 'disable' | 'enable' | 'revoke-sessions' | 'reset-password') {
    const description = action === 'reset-password' ? 'Replace the password and revoke existing sessions' : action === 'revoke-sessions' ? 'Revoke all current sessions (the participant can sign in again with their password)' : action === 'disable' ? 'Disable access and revoke current sessions' : 'Enable access (expired temporary passwords still need a reset)';
    if (!window.confirm(`${description} for ${account.username}, linked to ${account.participantId}?`)) return;
    const resetting = action === 'reset-password';
    void mutate(`/${account.id}/${resetting ? 'reset-password' : 'access'}`, { version: account.version, ...(resetting ? {} : { action }) }, resetting,
      resetting ? 'Password reset. Previous passwords and sessions no longer work.' : action === 'revoke-sessions' ? 'Current sessions revoked.' : action === 'disable' ? 'Participant account disabled.' : 'Participant account enabled.');
  }
  async function refresh() { setBusy(true); setError(''); try { await load(); } catch(cause) { setError(cause instanceof Error ? cause.message : 'Unable to refresh.'); } finally { setBusy(false); } }
  async function copyPassword() {
    if(!issued) return;
    try { await navigator.clipboard.writeText(issued.temporaryPassword); setCopied(true); }
    catch { setShowPassword(true); setError('Clipboard access was unavailable. Select and copy the displayed password.'); }
  }
  return <div className="account-manager">
    {error && <p role="alert">{error}</p>}{notice && <p role="status">{notice}</p>}
    {issued && <div className="issued-password"><h3>Save this temporary password</h3><p>Username: <strong>{issued.account.username}</strong> · Participant ID: {issued.account.participantId}</p><p>Expires: {issued.account.temporaryPasswordExpiresAt && new Date(issued.account.temporaryPasswordExpiresAt).toLocaleString()}. A password change is required on first login.</p>
      <label>Temporary password<input readOnly type={showPassword ? 'text' : 'password'} autoComplete="off" value={issued.temporaryPassword} /></label>
      <div className="admin-actions"><button onClick={() => setShowPassword(value => !value)}>{showPassword ? 'Hide password' : 'Show password'}</button><button onClick={() => void copyPassword()}>{copied ? 'Copied' : 'Copy password'}</button><button onClick={() => { setIssued(null); setShowPassword(false); }}>Dismiss password</button></div>
      <p>This password cannot be retrieved later. The display clears after five minutes or when you close this section. If it is lost, issue a reset. Nothing is emailed automatically.</p>
    </div>}
    <form onSubmit={create} className="account-create"><h3>Create participant account</h3><div className="admin-fields">
      <label>Login username<input required pattern="[a-zA-Z0-9._\-]{3,64}" maxLength={64} autoComplete="off" value={username} onChange={e => { setUsername(e.target.value); setMappingConfirmed(false); }} /></label>
      <label>Source participant ID<input required maxLength={64} autoComplete="off" value={participantId} onChange={e => { setParticipantId(e.target.value); setMappingConfirmed(false); }} /></label>
    </div><p>The ID must exist in the source participant registry and must not already be linked to an account. Usernames use 3–64 letters, numbers, dots, underscores or hyphens.</p>
    <label className="admin-confirm"><input type="checkbox" checked={mappingConfirmed} onChange={e => setMappingConfirmed(e.target.checked)} />I have verified that this login belongs to this participant ID.</label>
    <button disabled={busy || !mappingConfirmed || issued !== null}>Create and issue temporary password</button></form>
    <form className="account-search" onSubmit={event => { event.preventDefault(); setError(''); if(query.trim() === search && page === 0) void refresh(); else { setSearch(query.trim()); setPage(0); } }}><label>Find by username<input maxLength={64} value={query} onChange={e => setQuery(e.target.value)} /></label><button disabled={busy}>Search</button><button type="button" disabled={busy} onClick={() => void refresh()}>Refresh accounts</button></form>
    {busy && <p role="status">Please wait…</p>}
    {data && <><p>{data.totalAccounts} matching participant account{data.totalAccounts === 1 ? '' : 's'}</p><div className="admin-table"><table><thead><tr><th>Username / participant ID</th><th>Status</th><th>Access controls</th></tr></thead><tbody>
      {data.accounts.map(account => <tr key={account.id}><td><strong>{account.username}</strong><br />{account.participantId}</td><td>{statusLabels[account.status] ?? account.status}{account.temporaryPasswordExpiresAt && <><br /><small>Temporary password expires {new Date(account.temporaryPasswordExpiresAt).toLocaleString()}</small></>}</td><td><div className="admin-actions">
        <button disabled={busy || issued !== null || !account.enabled} onClick={() => act(account, 'reset-password')}>Reset password</button>
        <button disabled={busy || issued !== null} onClick={() => act(account, account.enabled ? 'disable' : 'enable')}>{account.enabled ? 'Disable' : 'Enable'}</button>
        <button disabled={busy || issued !== null || !account.enabled} onClick={() => act(account, 'revoke-sessions')}>Revoke sessions</button>
      </div></td></tr>)}
    </tbody></table></div>{!data.accounts.length && <p>No accounts found.</p>}
    <div className="admin-actions"><button disabled={busy || page === 0} onClick={() => setPage(value => value-1)}>Previous</button><span>Page {page+1} of {Math.max(1,data.totalPages)}</span><button disabled={busy || page+1 >= data.totalPages} onClick={() => setPage(value => value+1)}>Next</button></div></>}
  </div>;
}
