import { useQuery } from '@tanstack/react-query';
import { api } from '../api/client';
import { apiError } from '../api/errors';

/** 기다리는 검수와 신고. 프로필로 돌아올 때마다 다시 읽고, 읽지 못하면 숫자만 보이지 않는다 */
export function usePendingCounts(serviceAdmin: boolean) {
  return useQuery({
    queryKey: ['admin', 'pending-counts'],
    enabled: serviceAdmin,
    retry: false,
    refetchOnMount: 'always',
    queryFn: async () => {
      const { data, error, response } = await api.GET('/admin/pending-counts');
      if (!data) throw apiError(error, response);
      return data;
    },
  });
}
