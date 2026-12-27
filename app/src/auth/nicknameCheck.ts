import { useQuery } from '@tanstack/react-query';
import { api } from '../api/client';
import { ApiError, apiError } from '../api/errors';
import { useDebounced } from '../ui/kit';
import { signupDraft } from './signupDraft';

/**
 * 닉네임을 적다 멈추면 쓸 수 있는지 미리 본다. 자리를 잡아 두지는 않으므로 마지막 판단은 저장할 때 서버가 한다.
 * 물어보지 못하면(연결 · 횟수 넘음 · 앞 버전 서버) 아무것도 보이지 않는다.
 * checking은 적는 중이거나 답을 기다리는 동안만 참이다. 물어보지 못했으면 거짓이라 저장을 막지 않는다.
 * @param mine 회원이면 지금 닉네임, 가입 중이면 없음
 */
export function useNicknameCheck(typed: string, mine?: string): { hint?: string; error?: string; checking?: boolean } {
  const now = typed.trim().normalize('NFC');
  const nickname = useDebounced(now, 400);
  const settled = nickname === now && nickname.length >= 2 && nickname !== mine;
  const check = useQuery({
    queryKey: ['nickname-check', mine ?? null, nickname],
    enabled: settled,
    retry: false,
    staleTime: 10_000,
    gcTime: 10_000,
    queryFn: async () => {
      const { data, error, response } =
        mine === undefined
          ? await api.POST('/auth/signup/nickname-check', { body: { signupToken: signupDraft.token() ?? undefined, nickname } })
          : await api.GET('/me/nickname-check', { params: { query: { nickname } } });
      if (!data) throw apiError(error, response);
      return data;
    },
  });
  if (!settled) return { checking: now.length >= 2 && now !== mine };
  if (check.isLoading) return { checking: true };
  if (check.data) return check.data.available ? { hint: '쓸 수 있는 닉네임이에요' } : { error: '이미 쓰는 닉네임이에요' };
  return check.error instanceof ApiError ? { error: check.error.fieldError('nickname') } : {};
}
