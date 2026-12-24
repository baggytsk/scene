import type { EventCard, EventDetail } from '../event/api';
import { priceLabel, priceNoteLabel } from '../event/codes';
import { addDays, dayLabel, seoulDate, timeLabel, todaySeoul } from '../reservation/seoul';
import { REGIONS } from '../club/codes';

/** 웹 목업의 글 모양: '2027년 1월 16일 토요일 13:00'. 계산은 reservation/seoul.ts가 한다 */
const DAY_MS = 86400_000;
/** 마감 임박으로 보는 기간 */
const SOON_MS = 3 * DAY_MS;

/** '2027년 1월 16일 토요일' */
export const fullDay = (date: string) => `${Number(date.slice(0, 4))}년 ${dayLabel(date)}`;

type Timed = Pick<EventCard, 'startsAt'> & Partial<Pick<EventCard, 'kind' | 'source'>>;
/** 여러 주 이어지는 수업은 첫날만 저장한다 */
const fromOn = (kind: EventCard['kind'] | undefined) => (kind === 'CLASS' || kind === 'PROJECT' ? '부터' : '');

/** 시각만. 모르면 undefined */
export const clock = (e: Timed) => (e.source?.timeKnown === 'DATE_ONLY' ? undefined : timeLabel(e.startsAt));

/** 카드의 일시 */
export function whenLine(e: Timed): string {
  const day = `${fullDay(seoulDate(e.startsAt))}`;
  const time = clock(e);
  return time ? `${day} ${time}${fromOn(e.kind)}` : `${day}${fromOn(e.kind)}, 시간은 원본에서 확인`;
}

/** 상세의 일시. 끝나는 시각을 알면 함께 */
export function whenRange(e: Pick<EventDetail, 'startsAt' | 'endsAt' | 'kind' | 'source'>): string {
  const start = whenLine(e);
  if (fromOn(e.kind) || (e.source && e.source.timeKnown !== 'FULL')) return start;
  const first = seoulDate(e.startsAt);
  const last = seoulDate(e.endsAt);
  if (last === first) return `${start}부터 ${timeLabel(e.endsAt)}까지`;
  return `${start}부터 ${until(e.endsAt, first)}까지`;
}

/** 끝 · 마감 시각. 0시는 전날 24:00으로 적는다 */
function until(iso: string, sameDay?: string): string {
  const midnight = timeLabel(iso) === '00:00';
  const day = midnight ? addDays(seoulDate(iso), -1) : seoulDate(iso);
  const time = midnight ? '24:00' : timeLabel(iso);
  return day === sameDay ? time : `${fullDay(day)} ${time}`;
}

/** 신청 마감 한 줄: '2026년 12월 23일 수요일 24:00까지, 2일 3시간 남았어요' */
export function closingLine(iso: string, now = Date.now()): string {
  const left = Date.parse(iso) - now;
  if (left <= 0) return `${until(iso)}에 마감됐어요`;
  const hours = Math.floor(left / 3600_000);
  const text = hours >= 24 ? `${Math.floor(hours / 24)}일${hours % 24 ? ` ${hours % 24}시간` : ''}` : hours ? `${hours}시간` : `${Math.max(1, Math.floor(left / 60_000))}분`;
  return `${until(iso)}까지, ${text} 남았어요`;
}

/** 카드의 장소: '다리소극장, 서울' */
export const placeLine = (e: Pick<EventCard, 'placeName'> & Partial<Pick<EventCard, 'region'>>) => (e.region && !e.placeName.startsWith(REGIONS[e.region]) ? `${e.placeName}, ${REGIONS[e.region]}` : e.placeName);

/** 카드의 참가비. 금액을 모르면 주최자가 고른 무료 · 유료만 */
export function priceLine(e: Pick<EventCard, 'source' | 'paid' | 'minPrice' | 'maxPrice'>): string {
  if (e.source?.priceNote) return priceNoteLabel(e.source.priceNote);
  if (e.minPrice == null) return e.paid ? '유료' : '무료';
  return e.maxPrice != null && e.maxPrice !== e.minPrice ? `${priceLabel(e.minPrice)}부터` : priceLabel(e.minPrice);
}

/** 카드 위 한 줄. 모집 중처럼 당연한 상태는 적지 않는다 */
export function statusLine(e: Pick<EventCard, 'status' | 'applyClosed' | 'closesAt'>, applied: boolean, now = Date.now()): string | undefined {
  if (e.status === 'CANCELED') return '취소됨';
  if (applied) return '신청완료';
  if (e.applyClosed) return '신청 마감';
  return e.closesAt && Date.parse(e.closesAt) - now <= SOON_MS ? '신청 마감 임박' : undefined;
}

/** 이동할 곳 이름 ('docs.google.com') */
export function domainOf(url: string | undefined): string | undefined {
  try {
    return url ? new URL(url).hostname.replace(/^www\./, '') : undefined;
  } catch {
    return undefined;
  }
}

/** 하루 안의 순서. 시간을 모르는 행사는 맨 뒤 */
export const byClock = (a: EventCard, b: EventCard) => (clock(a) ?? '99').localeCompare(clock(b) ?? '99') || a.title.localeCompare(b.title);

export const isToday = (iso: string) => seoulDate(iso) === todaySeoul();
