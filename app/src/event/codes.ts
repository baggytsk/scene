import type { components } from '../api/schema';

export type EventKind = components['schemas']['EventCard']['kind'];
export type EventStatus = components['schemas']['EventCard']['status'];
export type ApplyMethod = components['schemas']['EventDetail']['applyMethod'];

export const EVENT_KINDS: Record<EventKind, string> = {
  WORKSHOP: '워크숍',
  BATTLE: '배틀',
  JAM: '잼',
  PERFORMANCE: '공연',
  PARTY: '파티',
  MEETUP: '교류 모임',
};

export const APPLY_METHODS: Record<ApplyMethod, string> = {
  IN_APP: '앱에서 신청',
  EXTERNAL: '외부 링크',
  ONSITE: '현장 접수',
};

export const kindCodes = Object.keys(EVENT_KINDS) as EventKind[];

/** 주최 쪽 목록 · 관리 화면의 상태 한 줄. 공개 중에도 수정본 검수가 따로 돈다 */
export function manageStatus(status: EventStatus, review?: { kind: string; status: string }): string {
  if (status === 'CANCELED') return '취소됨';
  if (status === 'REVIEW') return '검수 대기';
  if (status === 'REJECTED') return '반려 · 고쳐서 다시 신청할 수 있어요';
  if (review?.kind === 'CHANGE' && review.status === 'REVIEW') return '공개 중 · 수정 내용 검수 중';
  if (review?.kind === 'CHANGE' && review.status === 'REJECTED') return '공개 중 · 수정 내용 반려';
  return '공개 중';
}
