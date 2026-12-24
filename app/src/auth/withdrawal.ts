import { useMutation, useQuery } from '@tanstack/react-query';
import { api } from '../api/client';
import { apiError } from '../api/errors';
import { notify } from '../ui/kit';

/** 탈퇴 화면이 미리 보여 줄 것 (취소될 것 · 끝나는 날 · 먼저 넘길 동아리) */
export function useWithdrawalPreview() {
  return useQuery({
    queryKey: ['me', 'withdrawal'],
    gcTime: 0,
    queryFn: async () => {
      const { data, error, response } = await api.GET('/me/withdrawal');
      if (!data) {
        throw apiError(error, response);
      }
      return data;
    },
  });
}

export function useWithdraw() {
  return useMutation({
    mutationFn: async (body: { deletePosts: boolean; appleAuthorizationCode?: string }) => {
      const { data, error, response } = await api.POST('/me/withdrawal', { body });
      if (!data) {
        throw apiError(error, response);
      }
      return data;
    },
  });
}

/** 30일 안에 다시 로그인한 사람에게 한 번 */
export function notifyWithdrawalCanceled() {
  notify('탈퇴가 취소됐어요', '계정과 동아리 활동은 그대로예요. 취소된 예약과 행사 신청은 돌아오지 않아요.');
}
