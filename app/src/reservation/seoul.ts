/**
 * 예약 · 행사 시각은 기기 시간대가 아니라 서울 시각으로 보이고 입력한다.
 * 한국은 서머타임이 없어 UTC+9 고정으로 계산한다. 모든 계산은 `ms + 9h` 뒤 getUTC*로 하고,
 * getHours · getDay · new Date('YYYY-MM-DD')(기기 시간대 해석)는 쓰지 않는다.
 */
const OFFSET = 9 * 3600_000;
const DAY = 24 * 3600_000;
const WEEKDAYS = ['일', '월', '화', '수', '목', '금', '토'];

const pad = (n: number) => String(n).padStart(2, '0');

/** 'YYYY-MM-DD'의 서울 0시 (ms) */
function midnight(date: string): number {
  const [y, m, d] = date.split('-').map(Number);
  return Date.UTC(y, m - 1, d) - OFFSET;
}

/** 서울 벽시계로 옮긴 Date (getUTC*로만 읽는다) */
function wall(ms: number): Date {
  return new Date(ms + OFFSET);
}

function dateOfWall(w: Date): string {
  return `${w.getUTCFullYear()}-${pad(w.getUTCMonth() + 1)}-${pad(w.getUTCDate())}`;
}

export function isDate(value: unknown): value is string {
  return typeof value === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(value) && dateOfWall(wall(midnight(value))) === value;
}

export function todaySeoul(now = Date.now()): string {
  return dateOfWall(wall(now));
}

/** 지금 서울 시 (0~23) */
export function hourNow(now = Date.now()): number {
  return wall(now).getUTCHours();
}

export function seoulDate(iso: string): string {
  return dateOfWall(wall(Date.parse(iso)));
}

export function seoulHour(iso: string): number {
  return wall(Date.parse(iso)).getUTCHours();
}

export function seoulMinute(iso: string): number {
  return wall(Date.parse(iso)).getUTCMinutes();
}

/** '18:30' */
export function timeLabel(iso: string): string {
  return `${pad(seoulHour(iso))}:${pad(seoulMinute(iso))}`;
}

/** 서울 날짜 · 시 · 분 → '2026-12-14T19:00:00+09:00'. hour 24는 다음 날 0시 */
export function toIso(date: string, hour: number, minute = 0): string {
  const w = wall(midnight(date) + hour * 3600_000 + minute * 60_000);
  return `${dateOfWall(w)}T${pad(w.getUTCHours())}:${pad(w.getUTCMinutes())}:00+09:00`;
}

/** 칸 [date hour시, +1시)의 ms 범위 */
export function slotRange(date: string, hour: number): [number, number] {
  const start = midnight(date) + hour * 3600_000;
  return [start, start + 3600_000];
}

/** [startsAt, endsAt)이 [from, to)와 겹치는가 */
export function overlaps(startsAt: string, endsAt: string, from: number, to: number): boolean {
  return Date.parse(startsAt) < to && Date.parse(endsAt) > from;
}

export function addDays(date: string, days: number): string {
  return dateOfWall(new Date(midnight(date) + OFFSET + days * DAY));
}

/** 1(월) ~ 7(일), ISO */
export function weekday(date: string): number {
  const d = new Date(midnight(date) + OFFSET).getUTCDay();
  return d === 0 ? 7 : d;
}

/** 그 날이 든 주의 월요일 */
export function mondayOf(date: string): string {
  return addDays(date, 1 - weekday(date));
}

/** 서버(Java LocalDate.plusMonths)처럼 말일로 맞춘다: 8/31 + 6개월 = 2/28 */
export function plusMonths(date: string, months: number): string {
  const [y, m, d] = date.split('-').map(Number);
  const total = y * 12 + (m - 1) + months;
  const ny = Math.floor(total / 12);
  const nm = total % 12;
  const last = new Date(Date.UTC(ny, nm + 1, 0)).getUTCDate();
  return `${ny}-${pad(nm + 1)}-${pad(Math.min(d, last))}`;
}

/** '12/14(일)' */
export function dayLabel(date: string): string {
  const [, m, d] = date.split('-').map(Number);
  return `${m}/${d}(${WEEKDAYS[weekday(date) % 7]})`;
}

/** '12월 14일 일요일' */
export function longDayLabel(date: string): string {
  const [, m, d] = date.split('-').map(Number);
  return `${m}월 ${d}일 ${WEEKDAYS[weekday(date) % 7]}요일`;
}

/** 그 달 1일 */
export function monthOf(date: string): string {
  return `${date.slice(0, 8)}01`;
}

/** '12/14(일) 19:00' (push.md 알림 문구와 같은 모양) */
export function label(iso: string): string {
  return `${dayLabel(seoulDate(iso))} ${timeLabel(iso)}`;
}

/** '12/14(일) 19:00 ~ 21:00', 날을 넘기면 끝에도 날짜 */
export function rangeLabel(startsAt: string, endsAt: string): string {
  const untilMidnight = timeLabel(endsAt) === '00:00' && seoulDate(endsAt) === addDays(seoulDate(startsAt), 1);
  const sameDay = untilMidnight || seoulDate(startsAt) === seoulDate(endsAt);
  const end = untilMidnight ? '24:00' : timeLabel(endsAt);
  return `${label(startsAt)} ~ ${sameDay ? end : label(endsAt)}`;
}

/** 기기 시간대가 서울(+9)과 다른가. 다르면 화면에 '서울 시각' 한 줄 */
export function deviceIsNotSeoul(now = Date.now()): boolean {
  return new Date(now).getTimezoneOffset() !== -540;
}

/** 칸이 지났는가 (시작이 지금 이전) */
export function isPast(date: string, hour: number, now = Date.now()): boolean {
  return slotRange(date, hour)[0] <= now;
}

export function weekdayName(isoWeekday: number): string {
  return WEEKDAYS[isoWeekday % 7];
}
