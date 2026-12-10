import { useEffect, useState, type FormEvent, type ReactNode } from "react";
import { authPost, currentAccount, type Account } from "./authApi";

type Controls = { onSessionLost: () => void; onLogout: () => Promise<void> };

export function AuthGate({
  children, requiredRole = "PARTICIPANT",
}: {
  requiredRole?: Account["role"];
  children: (controls: Controls) => ReactNode;
}) {
  const [account, setAccount] = useState<Account | null>(null);
  const [checking, setChecking] = useState(true);
  const [busy, setBusy] = useState(false);
  const [username, setUsername] = useState("");
  const [password, setPassword] = useState("");
  const [newPassword, setNewPassword] = useState("");
  const [confirmation, setConfirmation] = useState("");
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");

  useEffect(() => {
    let active = true;
    currentAccount()
      .then((value) => {
        if (active) setAccount(value);
      })
      .catch(() => {
        if (active)
          setError(
            "Cannot reach the server. Check the connection and try signing in.",
          );
      })
      .finally(() => {
        if (active) setChecking(false);
      });
    return () => {
      active = false;
    };
  }, []);

  function clearPasswords() {
    setPassword("");
    setNewPassword("");
    setConfirmation("");
  }
  function sessionLost() {
    setAccount(null);
    clearPasswords();
    setNotice("Your session ended. Please sign in again.");
  }
  async function logout() {
    setBusy(true);
    setError("");
    try {
      const response = await authPost("/api/auth/logout");
      if (!response.ok)
        throw new Error("Could not sign out. Please try again.");
      setAccount(null);
      clearPasswords();
      setNotice("You have signed out.");
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Unable to sign out.");
    } finally {
      setBusy(false);
    }
  }

  async function submit(event: FormEvent) {
    event.preventDefault();
    setError("");
    setNotice("");
    const changing = account?.mustChangePassword;
    if (changing && newPassword !== confirmation) {
      setError("The new passwords do not match.");
      return;
    }
    if (
      changing &&
      ([...newPassword].length < 12 ||
        new TextEncoder().encode(newPassword).length > 72)
    ) {
      setError("Use at least 12 characters and no more than 72 UTF-8 bytes.");
      return;
    }
    setBusy(true);
    try {
      const response = changing
        ? await authPost("/api/auth/password", {
            currentPassword: password,
            newPassword,
          })
        : await authPost(
            "/api/auth/login",
            new URLSearchParams({ username, password }),
          );
      if (response.status === 429)
        throw new Error("Too many attempts. Wait a minute and try again.");
      if (!response.ok) {
        if (changing && response.status === 401) {
          sessionLost();
          return;
        }
        throw new Error(
          changing
            ? "Password change failed. Check your current password and choose a different new password of at least 12 characters."
            : "Sign-in failed. Check your username and password. If your temporary password expired, contact the study administrator.",
        );
      }
      clearPasswords();
      if (changing) {
        setAccount(null);
        setNotice("Password updated. Sign in with your new password.");
      } else {
        const next = await currentAccount();
        if (!next)
          throw new Error(
            "Your session could not be established. Please sign in again.",
          );
        setAccount(next);
      }
    } catch (cause) {
      setError(
        cause instanceof Error
          ? cause.message
          : "Unable to connect. Please try again.",
      );
    } finally {
      setBusy(false);
    }
  }

  if (checking)
    return (
      <main>
        <p role="status">Checking your session…</p>
      </main>
    );
  if (account && !account.mustChangePassword && account.role !== requiredRole)
    return <main><h1>Access restricted</h1><p>This page requires an authorized {requiredRole === "ADMIN" ? "administrator" : "participant"} account.</p>{error && <p role="alert">{error}</p>}<button disabled={busy} onClick={() => void logout()}>Sign out</button></main>;
  if (account && !account.mustChangePassword)
    return (
      <>
        {error && (
          <p className="auth-message" role="alert">
            {error}
          </p>
        )}
        {children({ onSessionLost: sessionLost, onLogout: logout })}
      </>
    );

  return (
    <main className="auth-page">
      <div className="auth-brand study-brand"><span className="brand-mark" aria-hidden="true">◈</span> Participant insights</div>
      <section className="auth-card">
        <h1>{account ? "Choose your password" : requiredRole === "ADMIN" ? "Administrator sign in" : "Welcome back"}</h1>
        <p>
          {account
            ? "Set your own password before accessing your account. Your temporary password can no longer be used after this change."
            : "Sign in using the account provided by your study administrator."}
        </p>
        <form onSubmit={submit}>
          {!account && (
            <label>
              Username
              <input
                required
                autoComplete="username"
                maxLength={64}
                value={username}
                onChange={(event) => setUsername(event.target.value)}
              />
            </label>
          )}
          <label>
            {account ? "Temporary password" : "Password"}
            <input
              required
              type="password"
              autoComplete="current-password"
              value={password}
              onChange={(event) => setPassword(event.target.value)}
            />
          </label>
          {account && (
            <>
              <label>
                New password
                <input
                  required
                  type="password"
                  autoComplete="new-password"
                  value={newPassword}
                  onChange={(event) => setNewPassword(event.target.value)}
                />
              </label>
              <label>
                Confirm new password
                <input
                  required
                  type="password"
                  autoComplete="new-password"
                  value={confirmation}
                  onChange={(event) => setConfirmation(event.target.value)}
                />
              </label>
              <p className="password-hint">
                Use at least 12 characters. A longer, unique passphrase works
                well.
              </p>
            </>
          )}
          {error && (
            <p role="alert" className="auth-message">
              {error}
            </p>
          )}
          {notice && <p role="status">{notice}</p>}
          <button disabled={busy} type="submit">
            {busy ? "Please wait…" : account ? "Set password" : "Sign in"}
          </button>
          {account && (
            <button disabled={busy} type="button" onClick={() => void logout()}>
              Sign out
            </button>
          )}
        </form>
        <p className="password-hint">
          Accounts are issued by the study administrator. There is no public
          registration.
        </p>
      </section>
    </main>
  );
}
