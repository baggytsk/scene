import { useMutation, useQuery } from '@tanstack/react-query';
import { router } from 'expo-router';
import { api } from '../api/client';
import { ShownError, apiError } from '../api/errors';
import type { components } from '../api/schema';
import { exceptMe, forgetMember, queryClient } from '../queryClient';
import { clearShortcut } from '../reservation/shortcut';
import { clearRecent } from '../search/recent';
import { notify } from '../ui/kit';
import { closeStacked, forgetReturn } from './returnTo';
import { readMe } from './session';
import { clearTokens } from './tokens';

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

type WithdrawalBody = components['schemas']['WithdrawalRequest'];

/** 신청이 저장되면 이 기기에서도 로그아웃하고 언제까지 취소할 수 있는지 알린다 */
export async function withdraw(body: WithdrawalBody): Promise<void> {
  const { data, error, response } = await api.POST('/me/withdrawal', { body });
  if (!data) {
    throw apiError(error, response);
  }
  forgetReturn();
  await clearTokens();
  await clearRecent();
  await clearShortcut();
  router.replace('/login');
  forgetMember();
  notify(
    '탈퇴를 신청했어요',
    `${withdrawalDay(data.completesAt)}에 계정이 지워져요. 그 전에 다시 로그인하면 취소할 수 있어요.` +
      (data.appleDisconnected === false ? '\n\nApple 연결은 직접 끊어 주세요: iPhone 설정 > 내 이름 > Apple로 로그인 > SCENE.' : ''),
  );
}

/** 취소는 저장됐는데 내 정보를 다시 읽지 못했다. 다시 취소하라고 하면 안 된다 */
export class WithdrawalCanceledError extends ShownError {
  constructor() {
    super('탈퇴 취소는 됐어요. 내 정보를 다시 읽지 못했어요. 다시 읽어 주세요.');
  }
}

/** 탈퇴를 신청한 회원이 취소한다. 활동으로 돌아왔는지 정지로 돌아왔는지는 내 정보를 다시 읽어 안다 */
export function useCancelWithdrawal() {
  return useMutation({
    mutationFn: async () => {
      const { error, response } = await api.DELETE('/me/withdrawal');
      if (response.ok) {
        // 대기 중에 거절된 조회를 비우고 내 정보만 다시 읽는다. 활동으로 돌아왔으면 화면이 그려지며 나머지를 읽는다
        queryClient.removeQueries(exceptMe);
        const me = await readMe().catch(() => {
          throw new WithdrawalCanceledError();
        });
        if (me?.status === 'SUSPENDED') {
          // 정지로 돌아왔으면 정지 화면만 보인다
          closeStacked();
          router.replace('/home');
        }
        return;
      }
      if (response.status >= 500 || response.status === 401) {
        throw apiError(error, response);
      }
      // 이 주소가 없는 앞 버전 서버는 로그인하면 취소한다
      throw new ShownError('로그아웃한 뒤 다시 로그인하면 취소돼요.');
    },
  });
}

/** '1월 24일' */
export const withdrawalDay = (iso: string) => new Intl.DateTimeFormat('ko-KR', { timeZone: 'Asia/Seoul', month: 'long', day: 'numeric' }).format(new Date(iso));

/** 앞 버전 서버에 로그인해 탈퇴가 저절로 취소됐을 때 */
export function notifyWithdrawalCanceled() {
  notify('탈퇴가 취소됐어요', '계정과 동아리 활동은 그대로예요. 취소된 예약과 행사 신청은 돌아오지 않아요.');
}
