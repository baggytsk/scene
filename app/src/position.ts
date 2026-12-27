import type { Me } from './auth/session';
import { GENRES } from './club/codes';
import { todaySeoul } from './reservation/seoul';

/** 입부한 해부터 세어 올해가 몇 년차 */
export const yearsSince = (joinedYear: number) => Number(todaySeoul().slice(0, 4)) - joinedYear + 1;

/** '비전공 8년차, 락킹 (주 장르)'. 적은 것이 없으면 undefined */
export function positionLabel(p: Me['position']): string | undefined {
  const major = p.danceMajor == null ? undefined : p.danceMajor ? '전공' : '비전공';
  const years = p.joinedYear ? `${yearsSince(p.joinedYear)}년차` : undefined;
  const genre = p.genres[0] ? `${GENRES[p.genres[0]]} (주 장르)` : undefined;
  return [[major, years].filter(Boolean).join(' '), genre].filter(Boolean).join(', ') || undefined;
}
