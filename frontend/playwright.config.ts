import { defineConfig, devices } from '@playwright/test';
export default defineConfig({
  testDir:'./browser-tests', fullyParallel:true, workers:2, retries:0,
  reporter:[['list'],['html',{open:'never'}]],
  use:{baseURL:'http://127.0.0.1:5187',trace:'retain-on-failure',screenshot:'only-on-failure',serviceWorkers:'block'},
  projects:[{name:'chromium',use:{...devices['Desktop Chrome']}}],
  webServer:{command:'npm run dev -- --config vite.browser-tests.config.ts',url:'http://127.0.0.1:5187',reuseExistingServer:false},
});
