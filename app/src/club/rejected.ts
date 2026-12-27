import { useQuery } from '@tanstack/react-query';
import { api } from '../api/client';
import { ApiError } from '../api/errors';
import { unwrap } from './api';

/** 이 주소를 모르는 앞 서버의 답 */
const UNKNOWN = [404, 405];

/** 90일 안에 거절된 내 가입 신청. 앞 서버에는 없으므로 빈 목록으로 본다. 그 밖의 실패는 화면이 다시 시도를 보인다 */
export function useRejectedApplications(enabled: boolean) {
  return useQuery({
    queryKey: ['me', 'clubs', 'rejected'] as const,
    queryFn: async () => {
      try {
        return await unwrap(api.GET('/me/club-applications/rejected'));
      } catch (e) {
        if (e instanceof ApiError && UNKNOWN.includes(e.problem.status)) return { items: [] };
        throw e;
      }
    },
    enabled,
  });
}
