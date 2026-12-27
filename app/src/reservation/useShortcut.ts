import type { MyClub } from '../club/api';
import { useMyReservations, useResources } from './api';
import { useSavedShortcut } from './shortcut';

type Target = { href: `/clubs/${string}`; label: string };

/** 가장 먼저 가입한 동아리. 목록은 최근 활동 순이라 첫 줄을 쓰면 여는 곳이 날마다 바뀐다. 가입한 때가 없으면(앞 서버) 바뀌지 않는 ID로 */
const joinedAt = (c: MyClub) => (c.joinedAt ? Date.parse(c.joinedAt) : Infinity);
const isEarlier = (a: MyClub, b: MyClub) => (joinedAt(a) === joinedAt(b) ? a.clubId < b.clubId : joinedAt(a) < joinedAt(b));
const firstJoined = (clubs: MyClub[]) => clubs.reduce((first, c) => (isEarlier(c, first) ? c : first));

/**
 * 여는 곳: 정한 공간 → 마지막 예약한 공간(나간 동아리와 지운 공간은 서버가 뺀다) → 가장 먼저 가입한 동아리.
 * 정해지기 전에는 pending. 읽지 못했으면 다른 곳으로 넘기지 않고 target을 비운다
 */
export function useShortcut(clubs: MyClub[]): { target?: Target; pending: boolean } {
  const saved = useSavedShortcut();
  const club = clubs.find((c) => c.clubId === saved.data?.clubId);
  const spaces = useResources(club?.clubId);
  const mine = useMyReservations(clubs.length > 0);
  if (!clubs.length) return { pending: false };
  if (saved.isPending || (club && spaces.isPending)) return { pending: true };
  if (club && !spaces.data) return { pending: false };
  const space = spaces.data?.items?.find((r) => r.resourceId === saved.data?.resourceId);
  if (club && space) return { pending: false, target: { href: `/clubs/${club.clubId}/reservations/spaces/${space.resourceId}`, label: `${club.name}, ${space.name}` } };
  if (!mine.data) return { pending: mine.isPending };
  const last = mine.data.lastReserved;
  if (last && clubs.some((c) => c.clubId === last.clubId)) {
    return { pending: false, target: { href: `/clubs/${last.clubId}/reservations/spaces/${last.resourceId}`, label: `${last.clubName}, ${last.resourceName}` } };
  }
  const first = firstJoined(clubs);
  return { pending: false, target: { href: `/clubs/${first.clubId}/reservations`, label: first.name } };
}
