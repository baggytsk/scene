import { clockLabel, dayLabel, eventLabel, eventRangeLabel, seoulDate } from '../reservation/seoul';
import type { EventCard } from './api';
import type { EventKind } from './codes';

type Timed = { startsAt: string; endsAt: string; kind: EventKind; source?: EventCard['source'] };

/** 여러 주 이어지는 수업은 첫날만 저장한다 */
const from = (kind: EventKind | undefined) => (kind === 'CLASS' || kind === 'PROJECT' ? '부터' : '');

/** 상세의 일시. 모은 행사는 끝이나 시각을 모를 수 있다: 서버가 서울 0시로 채운 값을 그대로 보이지 않는다 */
export function whenLabel({ startsAt, endsAt, kind, source }: Timed): string {
  if (source?.timeKnown === 'DATE_ONLY') return `${dayLabel(seoulDate(startsAt))}${from(kind)}, 시간 미정`;
  if (source?.timeKnown === 'START_ONLY' || from(kind)) return `${eventLabel(startsAt)}${from(kind)}`;
  return eventRangeLabel(startsAt, endsAt);
}

/** 목록 줄의 시각 */
export function clockOf({ startsAt, kind, source }: Pick<Timed, 'startsAt' | 'source'> & { kind?: EventKind }): string {
  return source?.timeKnown === 'DATE_ONLY' ? '시간 미정' : `${clockLabel(startsAt)}${from(kind)}`;
}
