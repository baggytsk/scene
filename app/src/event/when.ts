import { addDays, clockLabel, dayLabel, eventLabel, eventRangeLabel, monthDay, rangeLabel, seoulDate, timeLabel, todaySeoul, weekday, weekdayName } from '../reservation/seoul';
import type { EventCard } from './api';

type Kinded = Partial<Pick<EventCard, 'kind' | 'kinds'>>;
export type Weekly = NonNullable<EventCard['weekly']>;
export type Weekday = Weekly['days'][number];
type Timed = { startsAt: string; endsAt: string; source?: EventCard['source']; weekly?: Weekly } & Kinded;

/** 월요일부터 (ISO 1~7) */
export const WEEKDAY_CODES: Weekday[] = ['MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY', 'SUNDAY'];
export const weekdayOf = (date: string): Weekday => WEEKDAY_CODES[weekday(date) - 1];
/** '매주 화요일' · '매주 화, 목요일' */
export const weeklyLabel = (days: Weekday[]) => `매주 ${days.map((d) => weekdayName(WEEKDAY_CODES.indexOf(d) + 1)).join(', ')}요일`;

/** 여러 주 이어지는 수업은 첫날만 저장한다 */
export const from = ({ kind, kinds }: Kinded) => ((kinds ? kinds.join() : kind) === 'CLASS' ? '부터' : '');

/** 상세의 일시. 모은 행사는 끝이나 시각을 모를 수 있다: 서버가 서울 0시로 채운 값을 그대로 보이지 않는다 */
export function whenLabel({ startsAt, endsAt, source, ...kind }: Timed): string {
  if (kind.weekly) return detailWhen({ startsAt, endsAt, source, ...kind });
  if (source?.timeKnown === 'DATE_ONLY') return `${dayLabel(seoulDate(startsAt))}${from(kind)}, 시간 미정`;
  if (source?.timeKnown === 'START_ONLY' || from(kind)) return `${eventLabel(startsAt)}${from(kind)}`;
  return eventRangeLabel(startsAt, endsAt);
}

/** 목록 줄의 시각 */
export function clockOf({ startsAt, source, weekly, ...kind }: Pick<Timed, 'startsAt' | 'source' | 'weekly'> & Kinded): string {
  return source?.timeKnown === 'DATE_ONLY' ? '시간 미정' : `${clockLabel(startsAt)}${weekly ? '' : from(kind)}`;
}

/** 목록 카드와 상세의 일시: '12월 26일 토요일 13:30' · '매주 화요일 19:00'. 상세는 끝 시각과 해가 다르면 연도까지 */
export function cardWhen(e: Omit<Timed, 'endsAt'>): string {
  if (e.weekly) return `${weeklyLabel(e.weekly.days)}${e.source?.timeKnown === 'DATE_ONLY' ? ', 시간 미정' : ` ${timeLabel(e.startsAt)}`}`;
  const day = dayLabel(seoulDate(e.startsAt));
  return e.source?.timeKnown === 'DATE_ONLY' ? `${day}${from(e)}, 시간 미정` : `${day} ${timeLabel(e.startsAt)}${from(e)}`;
}

export function detailWhen(e: Timed): string {
  const first = seoulDate(e.startsAt);
  const year = first.slice(0, 4) === todaySeoul().slice(0, 4) ? '' : `${first.slice(0, 4)}년 `;
  if (e.weekly) {
    const end = !e.source && timeLabel(e.endsAt) !== '00:00' ? `–${timeLabel(e.endsAt)}` : '';
    return `${cardWhen(e)}${end}, ${year}${monthDay(first)}부터${e.weekly.until ? ` ${monthDay(e.weekly.until)}까지` : ''}`;
  }
  if (from(e) || e.source?.timeKnown === 'DATE_ONLY') return year + cardWhen(e);
  return year + (e.source?.timeKnown === 'START_ONLY' ? `${cardWhen(e)} 시작` : rangeLabel(e.startsAt, e.endsAt));
}

/** 마지막 수업일을 모르면 첫 수업부터 12주로 본다 (서버 WeeklyClass와 같은 값) */
const UNKNOWN_DAYS = 84;

/** 행사가 걸친 서울 날짜들 ([from, to) 안에서만). 끝 0시는 그 전날까지 */
export function daysOf(event: Pick<Timed, 'startsAt' | 'endsAt' | 'weekly'>, from: string, to: string): string[] {
  if (event.weekly) {
    const { days: weekdays, until } = event.weekly;
    const first = seoulDate(event.startsAt);
    const end = until ?? addDays(first, UNKNOWN_DAYS);
    const dates: string[] = [];
    for (let day = first < from ? from : first; day <= end && day < to; day = addDays(day, 1)) {
      if (weekdays.includes(weekdayOf(day))) dates.push(day);
    }
    return dates;
  }
  const last = seoulDate(new Date(Date.parse(event.endsAt) - 1).toISOString());
  const days: string[] = [];
  let day = seoulDate(event.startsAt);
  if (day < from) day = from;
  for (; day <= last && day < to; day = addDays(day, 1)) {
    days.push(day);
  }
  return days;
}
