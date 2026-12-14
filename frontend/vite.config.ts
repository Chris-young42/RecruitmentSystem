import { defineConfig } from 'vite';
import { cpSync } from 'node:fs';
import vue from '@vitejs/plugin-vue';
import tailwind from '@tailwindcss/vite';
import { fileURLToPath, URL } from 'node:url';
// Keep PDF resources local in dev and in the offline production bundle.
const pdfAssets = new URL('./node_modules/pdfjs-dist/', import.meta.url);
const publicDir = new URL('./node_modules/.resumei-public/', import.meta.url);
for (const name of ['cmaps', 'standard_fonts', 'wasm', 'iccs', 'LICENSE'])
  cpSync(new URL(name, pdfAssets), new URL('pdf/' + name, publicDir), { recursive: true });
export default defineConfig({
  publicDir: fileURLToPath(publicDir),
  plugins: [vue(), tailwind()],
  resolve: { alias: { '@': fileURLToPath(new URL('./src', import.meta.url)) } },
  server: { proxy: { '/api': process.env.API_PROXY || 'http://127.0.0.1:18080' } },
});
