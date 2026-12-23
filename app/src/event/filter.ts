import { areaCodes, genreCodes } from '../club/codes';
import type { EventFilter } from './api';
import { kindCodes } from './codes';

export const NO_FILTER: EventFilter = { kinds: [], genres: [], areas: [] };

export const toggled = <T,>(list: T[], item: T) => (list.includes(item) ? list.filter((x) => x !== item) : [...list, item]);

export type FilterParams = { kinds?: string; genres?: string; areas?: string };

/** 주소의 kinds=BATTLE,JAM → 필터. 모르는 값은 버린다 */
export function filterOf(params: FilterParams): EventFilter {
  const kinds = params.kinds?.split(',') ?? [];
  const genres = params.genres?.split(',') ?? [];
  const areas = params.areas?.split(',') ?? [];
  return { kinds: kindCodes.filter((k) => kinds.includes(k)), genres: genreCodes.filter((g) => genres.includes(g)), areas: areaCodes.filter((a) => areas.includes(a)) };
}

/** 비어도 모두 적는다 (빠지면 앞의 값이 남는다) */
export const filterQuery = (f: EventFilter) => `kinds=${f.kinds.join()}&genres=${f.genres.join()}&areas=${f.areas.join()}`;
