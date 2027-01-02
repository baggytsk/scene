import { addDays, monthDay, dayLabel, weekday } from './seoul';

/** 매주 열리는 공간의 가장 짧은 기간. 이보다 짧으면 다음에 열릴 때까지 빈 날이 생긴다 */
export const WEEKLY_MIN_DAYS = 7;

/** '항상 열려 있어요'로 저장하는 기간. 서버가 받는 가장 긴 기간 */
export const ALWAYS_DAYS = 365;

/**
 * 공간 설정의 미리보기에만 쓴다 (저장하기 전이라 서버가 모르는 값). 예약 화면은 서버가 준 bookableUntil을 쓴다.
 * 기간은 열린 날을 넣어 센다: 매일이면 오늘부터, 매주면 가장 최근의 여는 요일(오늘 포함)부터.
 * 매주인데 7일보다 짧게 저장된 공간은 서버처럼 7일로 센다. openWeekday는 1(월) ~ 7(일), 없으면 매일
 */
export function openingPreview(today: string, days: number, openWeekday?: number): { range: string; next: string } {
  const opened = openWeekday ? addDays(today, -((weekday(today) - openWeekday + 7) % 7)) : today;
  const until = addDays(opened, openWeekday ? Math.max(days, WEEKLY_MIN_DAYS) - 1 : days - 1);
  return {
    range: until === today ? `${monthDay(today)} 하루` : `${monthDay(today)}부터 ${monthDay(until)}까지`,
    next: openWeekday
      ? `${dayLabel(addDays(opened, 7))} 0시에 ${monthDay(addDays(until, 7))}까지 한 번에 열려요.`
      : `내일 0시에 ${monthDay(addDays(until, 1))}이 새로 열려요.`,
  };
}
