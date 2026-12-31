import type { components } from '../api/schema';
import { label, monthDay } from './seoul';
import { PENDING_LABEL } from '../ui/words';

type View = components['schemas']['ReservationView'];
export type ReservationStatus = View['status'];
export type EndReason = NonNullable<View['endReason']>;

export const STATUSES: Record<ReservationStatus, string> = {
  PENDING: PENDING_LABEL,
  CONFIRMED: '예약 확정',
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

/** 점검은 켠 다음 정시부터라 그 전에는 예정이다 */
export const maintenanceState = (m: { startsAt: string }) => (Date.parse(m.startsAt) > Date.now() ? '점검 예정' : '점검 중');

/** '점검 중, 바닥 공사, 12월 30일까지'. 시작 전이면 '점검 예정, 바닥 공사, 12월 28일 (월) 15:00부터 12월 30일까지' */
export const maintenanceText = (m: NonNullable<components['schemas']['ResourceView']['maintenance']>) =>
  `${maintenanceState(m)}, ${m.reason}, ${Date.parse(m.startsAt) > Date.now() ? `${label(m.startsAt)}부터 ` : ''}${monthDay(m.endsOn)}까지`;

/** 시간을 차지한 것 한 줄: '점검, 바닥 공사' · '차단된 시간, 대관' · '민지, 정기 연습' */
export const takenBy = (r: Pick<View, 'kind' | 'maintenance' | 'memo' | 'owner'>) =>
  [r.kind === 'BLOCK' ? (r.maintenance ? '점검' : '차단된 시간') : r.owner && personName(r.owner), r.memo].filter(Boolean).join(', ');

/** 부원 모두가 보는 짧은 글(물품 장소 · 점검 이유) 입력 칸 아래 */
export const PUBLIC_HINT = '부원 모두에게 보여요. 집 주소나 전화번호는 적지 마세요';
