export type Account = { username: string; mustChangePassword: boolean; role: "ADMIN" | "PARTICIPANT" };

export async function currentAccount(): Promise<Account | null> {
  const response = await fetch('/api/auth/me', { credentials: 'same-origin', cache: 'no-store' });
  if (response.status === 401) return null;
  if (!response.ok) throw new Error('Unable to check your session. Please try again.');
  const value: unknown = await response.json();
  if (typeof value !== 'object' || value === null
      || !('username' in value) || typeof value.username !== 'string'
      || !('role' in value) || (value.role !== 'ADMIN' && value.role !== 'PARTICIPANT')
      || !('mustChangePassword' in value) || typeof value.mustChangePassword !== 'boolean') {
    throw new Error('Unexpected account response.');
  }
  return value as Account;
}

// Fetch a fresh session-backed CSRF token before each mutation: login rotates it.
// Neither passwords nor session credentials are stored in localStorage.
export async function authPost(path: string, body?: URLSearchParams | object): Promise<Response> {
  const tokenResponse = await fetch('/api/auth/csrf', { credentials: 'same-origin', cache: 'no-store' });
  if (!tokenResponse.ok) throw new Error('Unable to start a secure request. Please try again.');
  const token = await tokenResponse.json();
  if (typeof token.headerName !== 'string' || typeof token.token !== 'string') {
    throw new Error('Unexpected security token response.');
  }
  const form = body instanceof URLSearchParams;
  return fetch(path, {
    method: 'POST', credentials: 'same-origin', cache: 'no-store',
    headers: { [token.headerName]: token.token,
      'Content-Type': form ? 'application/x-www-form-urlencoded' : 'application/json' },
    body: form ? body.toString() : JSON.stringify(body ?? {}),
  });
}
