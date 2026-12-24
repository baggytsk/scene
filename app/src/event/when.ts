import { addDays, clockLabel, dayLabel, eventLabel, eventRangeLabel, seoulDate } from '../reservation/seoul';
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

/** 좁은 정보 카드용: 날짜와 시간을 줄로 나눈다 ('오후'와 '2시'가 갈라지지 않게). 분까지 있는 긴 시간대는 끝 시각도 다음 줄로 */
export function inLines(label: string): string {
  return label
    .replace(/요일 (?=오)/g, '요일\n')
    .replace(', 시간 미정', '\n시간 미정')
    .replace(' – ', ' –\n')
    .replace(/(분)–|–(?=.*분)/, '$1–\n')
    .replace(/(오전|오후|밤) /g, '$1\u00A0');
}

/** 목록 줄의 시각 */
export function clockOf({ startsAt, kind, source }: Pick<Timed, 'startsAt' | 'source'> & { kind?: EventKind }): string {
  return source?.timeKnown === 'DATE_ONLY' ? '시간 미정' : `${clockLabel(startsAt)}${from(kind)}`;
}

/** 행사가 걸친 서울 날짜들 ([from, to) 안에서만). 끝 0시는 그 전날까지 */
export function daysOf(event: Pick<EventCard, 'startsAt' | 'endsAt'>, from: string, to: string): string[] {
  const last = seoulDate(new Date(Date.parse(event.endsAt) - 1).toISOString());
  const days: string[] = [];
  let day = seoulDate(event.startsAt);
  if (day < from) day = from;
  for (; day <= last && day < to; day = addDays(day, 1)) {
    days.push(day);
  }
  return days;
}
