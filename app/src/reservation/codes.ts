import type { components } from '../api/schema';

type View = components['schemas']['ReservationView'];
export type ReservationStatus = View['status'];
export type EndReason = NonNullable<View['endReason']>;

export const STATUSES: Record<ReservationStatus, string> = {
  PENDING: '승인 대기',
  CONFIRMED: '확정',
  REJECTED: '거절됨',
  CANCELED: '취소됨',
  RETURNED: '반납함',
};

/** 거절 · 취소 이유 */
export const END_REASONS: Record<EndReason, string> = {
  REJECTED_BY_APPROVER: '운영진이 거절했어요',
  OVERLAPPED: '같은 시간 다른 예약이 확정됐어요',
  EXPIRED: '시작할 때까지 승인되지 않았어요',
  CANCELED_BY_OWNER: '담당자가 취소했어요',
  CANCELED_BY_APPROVER: '운영진이 취소했어요',
  BLOCKED: '그 시간이 차단됐어요',
  RESOURCE_DELETED: '공간이 지워졌어요',
  MEMBER_LEFT: '담당자가 동아리를 나갔어요',
  CLUB_DELETED: '동아리가 지워졌어요',
  RECURRENCE_CHANGED: '정기 예약이 바뀌었어요',
};

/** 탈퇴를 마친 회원은 서버가 이름을 주지 않는다 */
export const personName = (person: { nickname?: string }) => person.nickname ?? '(탈퇴한 회원)';
