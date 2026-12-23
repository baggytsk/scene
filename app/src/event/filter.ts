import { genreCodes } from '../club/codes';
import type { EventFilter } from './api';
import { kindCodes } from './codes';

export const NO_FILTER: EventFilter = { kinds: [], genres: [] };

export const toggled = <T,>(list: T[], item: T) => (list.includes(item) ? list.filter((x) => x !== item) : [...list, item]);

/** 주소의 kinds=BATTLE,JAM → 필터. 모르는 값은 버린다 */
export function filterOf(params: { kinds?: string; genres?: string }): EventFilter {
  const kinds = params.kinds?.split(',') ?? [];
  const genres = params.genres?.split(',') ?? [];
  return { kinds: kindCodes.filter((k) => kinds.includes(k)), genres: genreCodes.filter((g) => genres.includes(g)) };
}

/** 비어도 둘 다 적는다 (빠지면 앞의 값이 남는다) */
export const filterQuery = (f: EventFilter) => `kinds=${f.kinds.join()}&genres=${f.genres.join()}`;
