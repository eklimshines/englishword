import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

export default defineConfig({
  plugins: [react()],
  envDir: '..', // 루트 .env 하나를 서버와 같이 씀 (VITE_ 로 시작하는 값만 브라우저에 노출)
  server: { proxy: { '/api': 'http://localhost:3000' } },
})
