# Login and participant access: walkthrough

This guide explains the account feature added to the existing dummy-database project.
It does not replace the source database or regenerate an existing population benchmark.

For routine participant account management, use `/admin` → **Manage accounts**. The local command workflow below is still supported.

## Try it

1. Keep PostgreSQL running with participant_privacy and participant_source_demo.
2. Stop the old backend before rebuilding/restarting it.
3. From the project root, run:

~~~powershell
.\create-account.ps1
~~~

Enter the database password, a new username such as participant003, the existing
source participant ID demo-003, and a temporary password of at least 12 characters.
The script asks twice for the temporary password without displaying it.
There is no default account or password. Usernames are case-sensitive.

The command checks the source participant exists, refuses duplicate usernames or
duplicate participant mappings, saves a bcrypt hash in app_user, and exits.
It runs without a web server and without creating a population summary.

4. Start the backend:

~~~powershell
.\run.ps1
~~~

5. Start the frontend in a second terminal:

~~~powershell
cd frontend
npm.cmd run dev
~~~

6. Open http://127.0.0.1:5173.
7. Sign in with the issued username and temporary password.
8. The page requires a new password before displaying any measurement.
9. Enter the temporary password, new password, and confirmation.
10. Sign in again using the new password. Once a release is published, you see the linked participant's score.

For demo-003, the original seeded score is 65. A second account linked to demo-004
shows 37, assuming the seed data has not changed. Both use the same saved benchmark.
To compare accounts in separate simultaneous sessions, use a separate browser
profile/private window. Tabs in one browser profile normally share session cookies.

The old public /api/demo/comparison endpoint no longer serves participant data.

## Password expiry and recovery

Temporary passwords expire 24 hours after creation/reset. Once a password is changed,
the temporary password is replaced, not retained as a second credential.

To issue a replacement temporary password for an existing username:

~~~powershell
.\create-account.ps1 -ResetPassword
~~~

This preserves the participant mapping, invalidates the previous credential version,
and forces another password change. Verify the participant's identity before doing
this operationally. The application does not send email, SMS, or passwords for you.
Deliver temporary credentials through your study's approved communication process.
There is no public registration or self-service recovery. Administrators can now create, reset, disable, enable, and revoke participant sessions through `/admin`; see `docs/ADMIN_PANEL.md`. The local script remains available for administrator bootstrap and recovery.

## Request flow

~~~text
Browser -> GET /api/auth/csrf -> session cookie + CSRF token
Browser -> POST /api/auth/login -> Spring Security checks password hash
        -> session ID rotates; temporary account has CHANGE_PASSWORD authority
Browser -> GET /api/auth/me -> username and mustChangePassword
Browser -> POST /api/auth/password -> validate current password, save new hash
        -> credential version increments and this session is invalidated
Browser -> POST /api/auth/login with new password -> PARTICIPANT authority
Browser -> GET /api/comparison/me -> database mapping selects own participant
Browser -> POST /api/auth/logout -> session invalidated and cookie removed
~~~

Each POST includes a fresh CSRF token fetched by the frontend. Cookies are sent
automatically to the same origin. No JWT or localStorage credential is used.

## Files and their responsibilities

### auth/UserAccount.java

A JPA entity mapped to app_user in participant_privacy, not the research/source DB.

- id: generated internal account ID.
- username: unique login name, independent of participant ID.
- participantId: unique link to an existing source participant.
- passwordHash: salted bcrypt encoding; never the plaintext password.
- mustChangePassword: prevents temporary-password accounts from viewing data.
- enabled: allows an administrator with database access to disable an account.
- temporaryPasswordExpiresAt: deadline for the initial/reset credential.
- credentialVersion: session revocation counter.
- rowVersion: JPA optimistic locking, preventing concurrent updates from silently
  overwriting each other.

changePassword clears the temporary state and increments credentialVersion.
resetTemporaryPassword restores temporary state and increments that version.
No controller returns this entity directly.

### auth/UserAccountRepository.java

Spring Data generates account lookups by username, ID, and participant ID.
Database unique constraints back up application checks against duplicate accounts.

### auth/PasswordConfiguration.java

Provides a BCryptPasswordEncoder with cost 12. Encoding generates a salt; matching
compares a supplied password against its stored hash. Passwords are not decrypted.

The service requires at least 12 Unicode code points and at most 72 UTF-8 bytes,
avoiding bcrypt's input-length limitation. Spaces are allowed and not trimmed.

### auth/AccountPrincipal.java

Represents the authenticated identity stored in Spring's server-side session.
Contains account ID, username, credential version, and login-time account state.
Its authority is CHANGE_PASSWORD until setup completes, then PARTICIPANT.

It implements UserDetails so Spring Security can inspect credentials and expiry.
It implements CredentialsContainer so Spring can erase the copied password hash
after successful authentication. No raw participant measurements are stored here.

Authorities alone are insufficient for revocation: endpoint services also check
current database state on each request.

### auth/AccountService.java

Implements UserDetailsService. Spring Security calls loadUserByUsername during
login, then its authentication provider verifies the supplied password.

createAccount validates the username and password, verifies that the source
participant exists, prevents duplicate mappings, and saves a temporary account.

resetTemporaryPassword issues a new 24-hour credential to an existing enabled
account. It never changes the participant mapping.

current validates the session principal against the current database row.
Disabled/deleted accounts, expired temporary credentials, and old credential
versions are rejected with 401. Existing sessions become unusable after a reset
or password change even if they still have an old cookie.

participantId additionally requires completed password setup, then returns the
server-controlled mapping used for the comparison.

changePassword rechecks the current password, validates the new password, rejects
reuse of the current password, and saves a new hash through JPA dirty checking.
@Transactional ensures the account update commits as a unit.

### auth/AuthController.java

GET /api/auth/csrf returns the header name and session-backed token expected by
Spring's CSRF filter. This is public so a signed-out browser can log in safely.

GET /api/auth/me returns only username and mustChangePassword after the fresh
database-state check. It does not disclose a password hash or arbitrary user data.

POST /api/auth/password accepts currentPassword and newPassword. After the
transaction succeeds, SecurityContextLogoutHandler clears authentication and
invalidates the current session. The client must log in again.

Login and logout themselves are processed by Spring Security filters, not by
custom controller password-comparison code.

### config/SecurityConfig.java

Defines the only allowed API routes. Public GETs: health and CSRF.
Login is public but still requires CSRF. Account inspection and password change
require authentication. Comparison requires PARTICIPANT authority.
All other routes are denied, including the old public demo comparison.

Form login reads username/password from a URL-encoded POST. Success returns 204;
failure returns a generic 401 without revealing whether the username exists,
the password was wrong, the account was disabled, or the credential expired.

Session fixation protection changes the session ID after login.
Logout requires POST with CSRF and removes JSESSIONID.
Request caching is disabled so the API does not redirect to a previously requested URL.
Default security headers include no-cache protections. Error dispatch preserves
the original error status without making ordinary routes public.

### auth/AuthenticationRateLimitFilter.java

Limits login and password-change attempts to 10 per remote address per clock
minute, separately for each route. Excess requests receive 429 with Retry-After.
The in-memory map is bounded and expired windows are removed.

This is a basic single-process limit, not a distributed or account-based abuse
prevention system. Behind Vite, requests share the proxy address. Production needs
trusted proxy handling and a shared limiter appropriate to the deployment.

### auth/ProvisionAccountRunner.java

Runs only under the provision-account profile. Reads the administrator-supplied
values, calls createAccount or resetTemporaryPassword, and prints completion
without printing credentials.

### ParticipantPrivacyApplication.java

Normal startup still starts Spring's web application.
With --provision-account, it runs with no web server, activates source-demo and
provision-account, then closes the application context after the command.

### create-account.ps1

Prompts for credentials without echoing them. Uses process environment variables,
not command-line password arguments or tracked files. Restores previous environment
values when finished. -ResetPassword switches to the recovery operation.
Environment variables are not a secret vault; the administrator's machine and
process access must still be trusted.

### Controlled releases and PopulationSummaryService

The startup initializer has been removed. Before comparisons are available, use
[the explicit release workflow](RELEASE_WORKFLOW.md) to account for existing results
and publish the current release. Creating accounts never generates statistics.
PopulationSummaryService only reads published results, checks source fingerprints,
and compares the participant selected by the account service. Missing or draft
releases return 503; reads do not spend budget.

### source/JdbcPopulationSource.java

No longer insists that demo-003 exists. Each account mapping is validated during
provisioning. Dataset validation, read-only SQL, and synthetic-data restrictions
remain unchanged.

### comparison/ComparisonController.java

GET /api/comparison/me receives AccountPrincipal from Spring Security.
It calls AccountService.participantId, then the summary service.
There is no client-controlled participant parameter: adding participantId to the
URL does not select someone else's record.

The response contains the signed-in participant's exact value and the shared
protected summary. The username supplies the display label.
The selected participant remains included in the population average.

### application-source-demo.properties

Sessions expire after 20 minutes of inactivity. Cookies are HttpOnly and SameSite=Lax.
Local HTTP uses secure=false; set SESSION_COOKIE_SECURE=true with HTTPS in deployment.
Server-side sessions are currently held in memory and disappear on backend restart.

### frontend/src/authApi.ts

currentAccount checks /api/auth/me and returns null for an unauthenticated browser.
authPost gets a fresh CSRF token before each POST, then sends it in the required
header. Login uses form encoding; password changes use JSON.
Fetching the token again matters because successful login clears the previous token.

### frontend/src/AuthGate.tsx

Checks the session when the page mounts and displays one of three states:
signed out, required password change, or the comparison application.

Contains controlled username/password inputs, password confirmation, error handling,
429 feedback, logout, and session-expiry handling. Clears password fields after
successful login/change/logout. Passwords only live transiently in form state.

After password change it returns to login rather than granting data access based
on a frontend flag. The server is the authority for account state.

### frontend/src/main.tsx and styles.css

The comparison is wrapped in AuthGate and only mounted for an account with
completed password setup. It calls the new /api/comparison/me endpoint.
401/403 responses return the user to login and unmount the comparison.
A Sign out button invokes the session logout flow.
Styles add the login and password forms without changing the comparison chart.

## Verification and limits

Integration tests use real HTTP requests, a cookie jar, and separate H2 source and
application databases. They exercise CSRF on login/change/logout, session rotation,
mandatory setup, expired and disabled accounts, password hashing, administrator
reset, old-session revocation, duplicate/invalid mappings, cross-participant query
tampering, logout, and reuse of a single saved population benchmark.
A non-web context test verifies account provisioning does not generate a release.
The rate-limit test checks that authentication attempts are blocked independently
of comparison reads. Frontend compilation checks TypeScript and builds the bundle.

These tests do not provision your PostgreSQL account or deliver participant
credentials. Run the administrator script yourself with your local database
password; no password should be pasted into chat.

Remaining before real-data deployment: reviewed DP mechanism and budget policy,
approval of the demo release/accounting rules, HTTPS, deployment review of schema migrations, deployment-aware
rate limiting/session storage, recovery operations and account audit procedures.
There is no automated email delivery, MFA, or self-service recovery in this change.

Spring references:
- https://docs.spring.io/spring-security/reference/7.0/servlet/authentication/passwords/form.html
- https://docs.spring.io/spring-security/reference/servlet/exploits/csrf.html

