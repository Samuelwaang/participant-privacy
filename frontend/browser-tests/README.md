# Browser tests

These Playwright tests run the real React interface in Chromium with a synthetic, in-memory API fixture. No backend, PostgreSQL credentials, accounts, releases, or real privacy allowance are used.

From the project root:

```powershell
npm.cmd --prefix frontend run test:browser
```

To watch the browser:

```powershell
npm.cmd --prefix frontend run test:browser:headed
```

To open the HTML report after a run:

```powershell
npm.cmd --prefix frontend run test:browser:report
```

On another machine, install dependencies and the test browser first:

```powershell
cd frontend
npm.cmd ci
npx.cmd playwright install chromium
npm.cmd run test:browser
```

The suite starts and stops its own Vite server on 127.0.0.1:5187. Leave that port free. It refuses to reuse an existing server. The test-only Vite config has no backend proxy. API requests are intercepted before navigation; unknown API routes fail instead of reaching Spring Boot, external origins are blocked, and service workers are disabled. Each test has an independent browser context and mock state.

Coverage:
- Mean only, percentile only and both: edit settings, confirm the correct fields and privacy-cost display, validate, generate, reload, open the saved draft, publish, sign out, and view participant results.
- Required review acknowledgement blocks progression.
- Mean/percentile cards appear only for the selected statistics.
- The comparison plot has a score dot and an average reference line.
- Publication errors remain visible and can be retried without another generation.
- A participant account sees the restricted-access screen at /admin.

These are frontend browser tests, not a replacement for backend integration tests. Mock budget amounts, publication and authentication simulate API contracts; they do not prove actual database transactions, authorization enforcement, differential privacy, or concurrent request handling. The existing Java tests cover those backend behaviors. No automated browser tests against the live Spring Boot/PostgreSQL stack are included yet.

Failures save screenshots and traces under frontend/test-results and an HTML report under frontend/playwright-report (ignored by Git). The generated artifacts contain synthetic data only. Use semantic labels and headings in tests so tests follow the participant/admin experience. Extend fixture.ts explicitly for new endpoints; do not add a live-backend fallback.

Check test types with `npm.cmd --prefix frontend run test:browser:types`. Playwright transpiles TypeScript when running; this separate command performs type checking.

Reference: https://playwright.dev/docs/mock and https://playwright.dev/docs/test-webserver
