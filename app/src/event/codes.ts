import { Linking } from 'react-native';
import type { components } from '../api/schema';
import { notify } from '../ui/kit';

export type EventKind = components['schemas']['EventCard']['kinds'][number];
export type EventStatus = components['schemas']['EventCard']['status'];
export type ApplyMethod = components['schemas']['EventDetail']['applyMethod'];

export const EVENT_KINDS: Record<EventKind, string> = {
  BATTLE: '배틀',
  COMPETITION: '경연',
  SHOWCASE: '쇼케이스',
  REGULAR_SHOW: '정기공연',
  PARTY: '파티',
  MEETUP: '세션',
  CLASS: '클래스',
  WORKSHOP: '워크샵',
};

export const APPLY_METHODS: Record<ApplyMethod, string> = {
  IN_APP: '앱 안 신청',
  EXTERNAL: '외부 링크',
  ONSITE: '현장 접수',
};

export const kindsLabel = (kinds: EventKind[]) => kinds.map((k) => EVENT_KINDS[k]).join(', ');

export const kindCodes = Object.keys(EVENT_KINDS) as EventKind[];

/** 탐색 탭의 두 갈래. 하루만 하는 워크샵은 행사, 여러 번 하는 클래스는 클래스. 둘 다인 행사는 양쪽에 나온다 */
export type EventTab = 'event' | 'class';
export const TAB_KINDS: Record<EventTab, EventKind[]> = { event: kindCodes.filter((k) => k !== 'CLASS'), class: ['CLASS'] };
export const tabOfKinds = (kinds: EventKind[]): EventTab => (kinds.length > 0 && kinds.every((k) => k === 'CLASS') ? 'class' : 'event');
const CLASS_KINDS: EventKind[] = ['CLASS', 'WORKSHOP'];
/** 공연만인가 (신청이 아니라 예매라고 읽는다) */
const SHOW_KINDS: EventKind[] = ['REGULAR_SHOW', 'SHOWCASE'];
export const isShow = (kinds: EventKind[]) => kinds.length > 0 && kinds.every((k) => SHOW_KINDS.includes(k));
/** 수업만인가 (이름표와 문구를 수업에 맞춘다) */
export const isClass = (kinds: EventKind[]) => kinds.length > 0 && kinds.every((k) => CLASS_KINDS.includes(k));
export const applyMethods = Object.keys(APPLY_METHODS) as ApplyMethod[];

/** 주최 쪽 목록 · 관리 화면의 상태 한 줄. 공개 중에도 수정본 검수가 따로 돈다 */
export function manageStatus(status: EventStatus, review?: { kind: string; status: string }): string {
  if (status === 'CANCELED') return '취소됨';
  if (status === 'REVIEW') return '검수 대기';
  if (status === 'REJECTED') return '반려, 수정 후 재신청 가능';
  if (review?.kind === 'CHANGE' && review.status === 'REVIEW') return '공개 중, 수정 내용 검수 중';
  if (review?.kind === 'CHANGE' && review.status === 'REJECTED') return '공개 중, 수정 내용 반려';
  return '공개 중';
}

/** 주최 쪽 목록의 배지. 공개 중은 기본 상태라 적지 않는다 */
export function manageBadge(status: EventStatus): string | undefined {
  if (status === 'PUBLISHED') return undefined;
  return status === 'CANCELED' ? '취소됨' : status === 'REVIEW' ? '검수 대기' : '반려';
}

/** '무료' · '12,000원' (기기 언어와 상관없이 쉼표) */
export function priceLabel(price: number): string {
  return price === 0 ? '무료' : `${won(price)}원`;
}

/** 모은 행사의 가격 글에서 '0.8만원'을 '8,000원'으로. 나머지 글은 원본 그대로 */
export const priceNoteLabel = (note: string) => note.replace(/(\d+(?:\.\d+)?)\s*만\s*원/g, (_, n: string) => `${won(Math.round(Number(n) * 10000))}원`);

const won = (n: number) => String(n).replace(/\B(?=(\d{3})+$)/g, ',');

/** 모든 종류에 정원이 있을 때만 '24 / 30명' (하나라도 없으면 합계 정원은 뜻이 없다) */
export function seatsLabel(tickets: { capacity?: number; remaining?: number }[]): string | undefined {
  const s = seatsOf(tickets);
  return s && `${s.taken} / ${s.all}명`;
}

function seatsOf(tickets: { capacity?: number; remaining?: number }[]) {
  if (!tickets.length || tickets.some((t) => t.capacity == null)) return undefined;
  const all = tickets.reduce((sum, t) => sum + t.capacity!, 0);
  return { all, taken: all - tickets.reduce((sum, t) => sum + (t.remaining ?? t.capacity!), 0) };
}

/** 신청 링크가 인스타 게시물인가 (신청 페이지가 따로 없는 행사). 출처가 아니라 신청 링크로 고른다 */
export const isInstagram = (url: string | undefined) => /^https?:\/\/([\w-]+\.)*instagram\.com([/?#]|$)/i.test(url ?? '');

/** 원본 · 신청 링크를 연다. 서버가 http · https만 받지만 여는 쪽에서도 한 번 더 본다 */
export function openLink(url: string | undefined) {
  if (url && /^https?:\/\//i.test(url)) {
    Linking.openURL(url).catch(() => notify('링크를 열지 못했어요', url));
  }
}

/** 찼나. 정원과 남은 자리는 관리하는 사람에게만 온다. full이 없는 앞 버전 서버면 남은 자리로 본다 */
export const isFull = (t: { full?: boolean; capacity?: number; remaining?: number }) => t.full ?? (t.capacity != null && t.remaining === 0);
