import type { MyClub } from '../club/api';
import { useMyReservations, useResources } from './api';
import { useSavedShortcut } from './shortcut';

/** 여는 곳: 정한 공간 → 마지막 예약한 공간 → 첫 동아리의 첫 공간. 나간 동아리나 지운 공간이면 다음 순서로 */
export function useShortcut(clubs: MyClub[]): { href: `/clubs/${string}`; label: string } | undefined {
  const saved = useSavedShortcut();
  const club = clubs.find((c) => c.clubId === saved.data?.clubId);
  const spaces = useResources(club?.clubId);
  const last = useMyReservations(clubs.length > 0).data?.lastReserved;
  if (!clubs.length || saved.isPending || (club && spaces.isPending)) return undefined;
  const space = spaces.data?.items?.find((r) => r.resourceId === saved.data?.resourceId);
  if (club && space) return { href: `/clubs/${club.clubId}/reservations/spaces/${space.resourceId}`, label: `${club.name}, ${space.name}` };
  if (last) return { href: `/clubs/${last.clubId}/reservations/spaces/${last.resourceId}`, label: `${last.clubName}, ${last.resourceName}` };
  return { href: `/clubs/${clubs[0].clubId}/reservations`, label: clubs[0].name };
}
