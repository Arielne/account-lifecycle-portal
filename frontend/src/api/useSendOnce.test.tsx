// useSendOnce: bấm đúp chỉ gọi API một lần; gửi xong hoặc gửi lỗi thì lần sau gửi được.
import type { ReactNode } from 'react'
import { act, renderHook, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { describe, expect, it, vi } from 'vitest'
import { useSendOnce } from './useSendOnce.ts'

const queryClient = new QueryClient()

function wrapper({ children }: { children: ReactNode }) {
  return <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
}

describe('useSendOnce', () => {
  it('Gọi hai lần liền nhau thì chỉ gửi lần đầu; gửi xong thì lần sau gửi được', async () => {
    // Chuẩn bị
    const save = vi.fn((name: string) => Promise.resolve(`đã lưu ${name}`))
    const { result } = renderHook(() => useSendOnce({ mutationFn: save }), { wrapper })

    // Chạy: hai lần trong cùng một lượt, React chưa kịp vẽ lại
    act(() => {
      result.current.mutate('An')
      result.current.mutate('Bình')
    })
    await waitFor(() => expect(result.current.data).toBe('đã lưu An'))
    act(() => result.current.mutate('Chi'))

    // Kiểm tra kết quả
    await waitFor(() => expect(result.current.data).toBe('đã lưu Chi'))
    expect(save.mock.calls.map(([name]) => name)).toEqual(['An', 'Chi'])
  })

  it('Gửi lỗi thì gửi lại được', async () => {
    // Chuẩn bị
    const save = vi.fn<() => Promise<string>>()
      .mockRejectedValueOnce(new Error('mất mạng'))
      .mockResolvedValue('đã lưu')
    const onError = vi.fn()
    const options = { mutationFn: () => save(), onError: () => onError() }
    const { result } = renderHook(() => useSendOnce(options), { wrapper })

    // Chạy
    act(() => result.current.mutate())
    await waitFor(() => expect(onError).toHaveBeenCalledTimes(1))
    act(() => result.current.mutate())

    // Kiểm tra kết quả
    await waitFor(() => expect(result.current.data).toBe('đã lưu'))
    expect(save).toHaveBeenCalledTimes(2)
  })
})
