import { addDays, hourNow, plusMonths, todaySeoul, weekday } from './seoul';

/** 정기 예약 최대 기간 (서버 MAX_MONTHS) */
const MAX_MONTHS = 6;

/**
 * 첫 회차 날짜: 오늘이 그 요일이고 시작 시가 지금 서울 시보다 뒤면 오늘, 아니면 다음 그 요일.
 * 서버는 지난 회차를 조용히 빼므로, 첫 회차를 미래로 잡아 회차가 모자라지 않게 한다
 */
export function firstOccurrence(isoWeekday: number, startHour: number, now = Date.now()): string {
  const today = todaySeoul(now);
  const gap = (isoWeekday - weekday(today) + 7) % 7;
  if (gap === 0 && startHour <= hourNow(now)) return addDays(today, 7);
  return addDays(today, gap);
}

/** 끝일 = 시작일 + (주 − 1) × 7 */
export function endsOnOf(startsOn: string, weeks: number): string {
  return addDays(startsOn, (weeks - 1) * 7);
}

/** 아직 시작하지 않은 회차의 날짜 (시작일부터 끝일까지 그 요일) */
export function upcomingDates(isoWeekday: number, startHour: number, startsOn: string, endsOn: string): string[] {
  const dates: string[] = [];
  for (let d = firstOccurrence(isoWeekday, startHour); d <= endsOn; d = addDays(d, 7)) {
    if (d >= startsOn) dates.push(d);
  }
  return dates;
}

/** 끝일이 시작일 + 6개월을 넘지 않는 가장 큰 주 수 (26~27) */
export function maxWeeks(startsOn: string): number {
  const limit = plusMonths(startsOn, MAX_MONTHS);
  let weeks = 1;
  while (endsOnOf(startsOn, weeks + 1) <= limit) weeks += 1;
  return weeks;
}

/** 고치기 화면의 끝일 상한 */
export function lastEndsOn(startsOn: string): string {
  return plusMonths(startsOn, MAX_MONTHS);
}

/** '19:00–21:00' (끝 24는 24:00) */
export function hoursLabel(startHour: number, endHour: number): string {
  const p = (n: number) => `${String(n).padStart(2, '0')}:00`;
  return `${p(startHour)}–${p(endHour)}`;
}
