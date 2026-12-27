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

/** 그 날이 든 주의 일요일 (달력) */
export function sundayOf(date: string): string {
  return addDays(date, -(weekday(date) % 7));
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

/** '12월 14일' */
export function monthDay(date: string): string {
  const [, m, d] = date.split('-').map(Number);
  return `${m}월 ${d}일`;
}

/** '12월 14일 일요일' */
export function dayLabel(date: string): string {
  return `${monthDay(date)} ${WEEKDAYS[weekday(date) % 7]}요일`;
}

/** '12월 14일 – 20일', 달이 바뀌면 '12월 28일 – 1월 3일' */
export function daysLabel(from: string, to: string): string {
  return from === to ? monthDay(from) : `${monthDay(from)} – ${from.slice(0, 7) === to.slice(0, 7) ? `${Number(to.slice(8))}일` : monthDay(to)}`;
}

/** '방금' · '5분 전' · '3시간 전' · '어제' · '12월 16일' (서울 날짜) */
export function ago(iso: string, now = Date.now()): string {
  const minutes = Math.floor((now - Date.parse(iso)) / 60_000);
  if (minutes < 1) return '방금';
  if (minutes < 60) return `${minutes}분 전`;
  const date = seoulDate(iso);
  const today = todaySeoul(now);
  if (date === today) return `${Math.floor(minutes / 60)}시간 전`;
  if (date === addDays(today, -1)) return '어제';
  return date.slice(0, 4) === today.slice(0, 4) ? monthDay(date) : `${Number(date.slice(0, 4))}년 ${monthDay(date)}`;
}

/** 그 달 1일 */
export function monthOf(date: string): string {
  return `${date.slice(0, 8)}01`;
}

/** 예약 시각: '12월 14일 일요일 19:00' */
export function label(iso: string): string {
  return `${dayLabel(seoulDate(iso))} ${timeLabel(iso)}`;
}

/** 가까운 예약: '오늘 19:00' · '내일 19:00' · '12월 14일 일요일 19:00' */
export function soonLabel(iso: string, now = Date.now()): string {
  const date = seoulDate(iso);
  const today = todaySeoul(now);
  const day = date === today ? '오늘' : date === addDays(today, 1) ? '내일' : dayLabel(date);
  return `${day} ${timeLabel(iso)}`;
}

/** 시작 · 끝을 잇는다. 날을 넘기면 끝에도 날짜 */
function joinRange(startsAt: string, endsAt: string, full: (iso: string) => string, clock: (iso: string) => string, midnightText: string): string {
  const untilMidnight = timeLabel(endsAt) === '00:00' && seoulDate(endsAt) === addDays(seoulDate(startsAt), 1);
  if (untilMidnight) return `${full(startsAt)}–${midnightText}`;
  return seoulDate(startsAt) === seoulDate(endsAt) ? `${full(startsAt)}–${clock(endsAt)}` : `${full(startsAt)} – ${full(endsAt)}`;
}

/** 'D-1' · 'D-day'. 지났으면 undefined */
export function dDay(iso: string, now = Date.now()): string | undefined {
  if (Date.parse(iso) <= now) return undefined;
  const days = Math.round((Date.parse(seoulDate(iso)) - Date.parse(todaySeoul(now))) / 86400_000);
  return days ? `D-${days}` : 'D-day';
}

/** 몇 시간짜리인가 */
export const hoursBetween = (startsAt: string, endsAt: string) => Math.round((Date.parse(endsAt) - Date.parse(startsAt)) / 3600_000);

/** 예약 시간: '12월 14일 일요일 19:00–21:00' */
export function rangeLabel(startsAt: string, endsAt: string): string {
  return joinRange(startsAt, endsAt, label, timeLabel, '24:00');
}

/** 행사 시각: '오후 2시' · '오전 11시 30분' */
export function clockLabel(iso: string): string {
  const h = seoulHour(iso);
  const m = seoulMinute(iso);
  return `${h < 12 ? '오전' : '오후'} ${h % 12 || 12}시${m ? ` ${m}분` : ''}`;
}

/** 행사 시각: '12월 19일 토요일 오후 2시' */
export function eventLabel(iso: string): string {
  return `${dayLabel(seoulDate(iso))} ${clockLabel(iso)}`;
}

/** 행사 기간: '12월 19일 토요일 오후 2시–오후 6시' */
export function eventRangeLabel(startsAt: string, endsAt: string): string {
  return joinRange(startsAt, endsAt, eventLabel, clockLabel, '밤 12시');
}

/** 기기 시간대가 서울(+9)과 다른가. 다르면 화면에 '서울 시각' 한 줄 */
export function deviceIsNotSeoul(now = Date.now()): boolean {
  return new Date(now).getTimezoneOffset() !== -540;
}

/** 오늘에 걸친 예약인가. 어제 시작해 오늘 끝나는 것도 (이미 끝났으면 아니다) */
export function isToday(r: { startsAt: string; endsAt: string }, now = Date.now()): boolean {
  const [from] = slotRange(todaySeoul(now), 0);
  return overlaps(r.startsAt, r.endsAt, Math.max(from, now), from + DAY);
}

/** 오늘 카드의 시각: '오늘 19:00', 어제 시작했으면 '오늘 01:00까지' */
export function todayLabel(r: { startsAt: string; endsAt: string }): string {
  return seoulDate(r.startsAt) < todaySeoul() ? `${soonLabel(r.endsAt)}까지` : `오늘 ${timeLabel(r.startsAt)}`;
}

/** 칸이 지났는가 (시작이 지금 이전) */
export function isPast(date: string, hour: number, now = Date.now()): boolean {
  return slotRange(date, hour)[0] <= now;
}

export function weekdayName(isoWeekday: number): string {
  return WEEKDAYS[isoWeekday % 7];
}
