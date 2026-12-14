import { defineConfig } from '@playwright/test'
export default defineConfig({
  testDir: 'tests',
  workers: 1,
  timeout: 65000,
  use: {
    actionTimeout: 7000,
    baseURL: 'http://127.0.0.1:18081',
    launchOptions: { executablePath: process.env.CHROME },
  },
})
