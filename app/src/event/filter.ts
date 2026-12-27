import { areaCodes, genreCodes, type Genre } from '../club/codes';
import type { EventFilter } from './api';
import { TAB_KINDS, type EventTab } from './codes';

export const NO_FILTER: EventFilter = { kinds: [], genres: [], areas: [] };

export const toggled = <T,>(list: T[], item: T) => (list.includes(item) ? list.filter((x) => x !== item) : [...list, item]);

/** 내 장르를 뺀 나머지 */
export const withoutMine = (genres: Genre[], mine: Genre[]) => genres.filter((g) => !mine.includes(g));

export type FilterParams = { tab?: string; kinds?: string; genres?: string; areas?: string };

export const tabOf = (params: { tab?: string }): EventTab => (params.tab === 'class' ? 'class' : 'event');

/** 유형을 고르지 않았으면 그 갈래의 모두 */
export const withTab = (f: EventFilter, tab: EventTab): EventFilter => (f.kinds.length ? f : { ...f, kinds: TAB_KINDS[tab] });

/** 주소의 kinds=BATTLE,PARTY → 필터. 모르는 값은 버린다 */
export function filterOf(params: FilterParams): EventFilter {
  const kinds = params.kinds?.split(',') ?? [];
  const genres = params.genres?.split(',') ?? [];
  const areas = params.areas?.split(',') ?? [];
  return { kinds: TAB_KINDS[tabOf(params)].filter((k) => kinds.includes(k)), genres: genreCodes.filter((g) => genres.includes(g)), areas: areaCodes.filter((a) => areas.includes(a)) };
}

/** 비어도 모두 적는다 (빠지면 앞의 값이 남는다) */
export const filterQuery = (f: EventFilter, tab: EventTab) => `tab=${tab}&kinds=${f.kinds.join()}&genres=${f.genres.join()}&areas=${f.areas.join()}`;
