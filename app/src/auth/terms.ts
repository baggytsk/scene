import { useQuery } from '@tanstack/react-query';
import { api } from '../api/client';
import { apiError } from '../api/errors';

/** 약관 목록. 이름 · 버전 · 주소는 서버가 정한다 */
export function useTerms() {
  return useQuery({
    queryKey: ['terms'],
    queryFn: async () => {
      const { data, error, response } = await api.GET('/terms');
      if (!data) {
        throw apiError(error, response);
      }
      return data;
    },
  });
}

/** 전문이 올라온 약관인가 */
export const hasPage = (url: string) => /^https?:\/\//.test(url);
