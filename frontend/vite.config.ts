/// <reference types="vitest/config" />
// Dòng trên cho TypeScript biết mục `test` (cấu hình của Vitest) bên dưới.
import { availableParallelism } from 'node:os'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// Backend Spring Boot chạy trên máy (IDE hoặc mvnw) ở cổng 8081.
// Phải ghi rõ changeOrigin: false. Nếu viết rút gọn '/api/': 'http://localhost:8081' thì Vite tự bật changeOrigin,
// đổi Host thành localhost:8081, và backend tạo sai địa chỉ quay về khi đăng nhập.
const backendProxy = { target: 'http://localhost:8081', changeOrigin: false }

// https://vite.dev/config/
export default defineConfig({
  plugins: [react()],
  server: {
    // Vite proxy: request tới 4 đường dẫn này được chuyển sang backend, nên trình duyệt thấy React
    // và backend cùng một origin (localhost:5173), giống như khi đi qua Nginx ở cổng 80.
    // Giữ nguyên Host localhost:5173 để backend tạo đúng địa chỉ quay về khi đăng nhập.
    proxy: {
      '/api/': backendProxy,
      '/oauth2/': backendProxy,
      '/login/oauth2/': backendProxy,
      '/logout': backendProxy,
    },
  },
  // Vitest: chạy test trong jsdom (trình duyệt giả bằng JavaScript), không cần mở trình duyệt thật.
  test: {
    environment: 'jsdom',
    setupFiles: './src/setupTests.ts',
    // Lần render đầu của Table, Form của AntD trong jsdom mất vài giây khi máy đang chạy backend và Vite;
    // mức mặc định 5 giây làm test trượt vì chậm chứ không phải vì sai. Nâng lên 20 giây cho mỗi test.
    testTimeout: 20000,
    // Máy nhiều nhân mà mở hết luồng thì mỗi test chậm gấp mấy lần và vẫn quá 20 giây, trong khi tổng thời gian không
    // nhanh hơn: tối đa 8 luồng.
    maxWorkers: Math.min(8, Math.max(1, availableParallelism() - 1)),
  },
})