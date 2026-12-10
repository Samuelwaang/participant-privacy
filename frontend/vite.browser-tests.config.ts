import { defineConfig } from 'vite';
// No backend proxy: browser tests cannot forward requests to the running app.
export default defineConfig({ server: { host:'127.0.0.1',port:5187,strictPort:true } });
