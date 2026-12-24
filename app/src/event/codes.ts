import { Linking } from 'react-native';
import type { components } from '../api/schema';
import { notify } from '../ui/kit';

export type EventKind = components['schemas']['EventCard']['kind'];
export type EventStatus = components['schemas']['EventCard']['status'];
export type ApplyMethod = components['schemas']['EventDetail']['applyMethod'];

export const EVENT_KINDS: Record<EventKind, string> = {
  BATTLE: '배틀',
  PERFORMANCE: '공연',
  WORKSHOP: '워크샵',
  CLASS: '클래스',
  PROJECT: '공연 프로젝트',
  PARTY: '파티',
  JAM: '잼',
  MEETUP: '세션',
};

export const APPLY_METHODS: Record<ApplyMethod, string> = {
  IN_APP: '앱 안 신청',
  EXTERNAL: '외부 링크',
  ONSITE: '현장 접수',
};

export const kindCodes = Object.keys(EVENT_KINDS) as EventKind[];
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

/** 주최 쪽 목록의 배지 */
export function manageBadge(status: EventStatus): { label: string; tone: 'strong' | 'default' | 'danger' } {
  if (status === 'PUBLISHED') return { label: '공개 중', tone: 'strong' };
  if (status === 'CANCELED') return { label: '취소됨', tone: 'danger' };
  return { label: status === 'REVIEW' ? '검수 대기' : '반려', tone: 'default' };
}

/** '무료' · '12,000원' (기기 언어와 상관없이 쉼표) */
export function priceLabel(price: number): string {
  return price === 0 ? '무료' : `${won(price)}원`;
}

/** 모은 행사의 가격 글에서 '0.8만원'을 '8,000원'으로. 나머지 글은 원본 그대로 */
export const priceNoteLabel = (note: string) => note.replace(/(\d+(?:\.\d+)?)\s*만\s*원/g, (_, n: string) => `${won(Math.round(Number(n) * 10000))}원`);

const won = (n: number) => String(n).replace(/\B(?=(\d{3})+$)/g, ',');

/** '28 / 32명 신청 중' · '정원 제한 없음'. 서버는 없는 정원을 null로 준다. 남은 자리는 누구에게나 오고 신청 수는 관리자에게만 온다 */
export function seatLabel(t: { capacity?: number; remaining?: number }): string {
  if (t.capacity == null) return '정원 제한 없음';
  const left = t.remaining ?? t.capacity;
  return left === 0 ? '정원 마감' : `${t.capacity - left} / ${t.capacity}명 신청 중`;
}

/** 모든 종류에 정원이 있을 때만 '24 / 30명' (하나라도 없으면 합계 정원은 뜻이 없다) */
export function seatsLabel(tickets: { capacity?: number; remaining?: number }[]): string | undefined {
  const s = seatsOf(tickets);
  return s && `${s.taken} / ${s.all}명`;
}

/** 상세 제목 아래 '28명 신청했어요, 정원 32명' */
export function peopleLabel(tickets: { capacity?: number; remaining?: number }[]): string | undefined {
  const s = seatsOf(tickets);
  return s && `${s.taken ? `${s.taken}명 신청했어요, ` : ''}정원 ${s.all}명`;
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

export const isFull = (t: { capacity?: number; remaining?: number }) => t.capacity != null && t.remaining === 0;
