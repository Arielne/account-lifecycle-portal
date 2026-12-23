// useMutation cho các nút Lưu, Duyệt, Từ chối, Hủy phiếu, Gửi lô, Xuất báo cáo: bấm đúp chỉ gửi một lần. Khóa nút bằng
// isPending chưa đủ: Form kiểm các ô xong mới gửi và React vẽ lại thì nút mới khóa, nên lần bấm thứ hai lọt qua, gửi
// thêm một yêu cầu và hiện báo lỗi trùng ngay cạnh câu báo thành công.
import { useRef } from 'react'
import { useMutation, type UseMutationOptions } from '@tanstack/react-query'

type SendOptions<TData, TVariables> = Omit<UseMutationOptions<TData, Error, TVariables>, 'onSettled'>

export function useSendOnce<TData, TVariables = void>(options: SendOptions<TData, TVariables>) {
  // Ref đổi giá trị ngay lúc gửi, không chờ React vẽ lại như state.
  const isSending = useRef(false)
  const { data, isPending, mutate: send } = useMutation({
    ...options,
    // Chạy sau onSuccess, onError: gửi xong thì lần sau gửi được. Nút vẫn khóa bằng isPending tới khi màn vẽ lại.
    onSettled: () => {
      isSending.current = false
    },
  })

  function mutate(variables: TVariables) {
    if (isSending.current) {
      return
    }
    isSending.current = true
    send(variables)
  }

  return { data, isPending, mutate }
}
