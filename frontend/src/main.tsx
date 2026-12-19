// Điểm vào của React: bọc toàn app bằng các provider dùng chung rồi hiển thị router.
import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { App as AntApp, ConfigProvider } from 'antd'
import viVN from 'antd/locale/vi_VN'
import { QueryClientProvider } from '@tanstack/react-query'
import { RouterProvider } from 'react-router/dom'
import 'antd/dist/reset.css'
import { createQueryClient } from './api/queryClient.ts'
import SessionExpiredModal from './api/SessionExpiredModal.tsx'
import { router } from './router.tsx'
import { theme } from './theme/theme.ts'

// Nơi TanStack Query giữ cache kết quả gọi API, dùng chung cho toàn app; lỗi 4xx thì báo ngay, không gọi lại.
const queryClient = createQueryClient()

// ConfigProvider: theme token và chữ tiếng Việt cho mọi component AntD.
// AntApp: cho phép gọi message, notification, modal qua App.useApp() trong component.
// SessionExpiredModal: hộp thoại khi phiên hết hạn.
// CurrentUserProvider (gọi /api/me) nằm trong router, để trang /loi-dang-nhap không phải đăng nhập.
createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <ConfigProvider theme={theme} locale={viVN}>
      <AntApp>
        <SessionExpiredModal />
        <QueryClientProvider client={queryClient}>
          <RouterProvider router={router} />
        </QueryClientProvider>
      </AntApp>
    </ConfigProvider>
  </StrictMode>,
)