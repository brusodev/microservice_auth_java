import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

// Dev server em 5173 (já liberado no CORS do backend).
export default defineConfig({
  plugins: [react()],
  server: { port: 5173 },
})
