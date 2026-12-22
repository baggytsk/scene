import { useQueries } from '@tanstack/react-query';
import { api } from '../api/client';
import { keys, myPermissions, unwrap, type MyClub } from '../club/api';

/** 내 동아리 중 행사를 동아리 명의로 열 수 있는 곳 ('동아리 정보 · 행사' 권한). 권한은 동아리 미리보기에만 있다 */
export function useHostableClubs(clubs: MyClub[]) {
  const active = clubs.filter((c) => c.status === 'ACTIVE');
  const previews = useQueries({
    queries: active.map(({ clubId }) => ({
      queryKey: keys.club(clubId),
      queryFn: () => unwrap(api.GET('/clubs/{clubId}', { params: { path: { clubId } } })),
    })),
  });
  return {
    isPending: previews.some((p) => p.isPending),
    items: active.filter((_, i) => myPermissions(previews[i]?.data).has('CLUB_MANAGE')).map(({ clubId, name }) => ({ clubId, name })),
  };
}
