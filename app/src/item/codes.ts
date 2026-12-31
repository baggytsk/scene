import { END_REASONS, personName, type EndReason } from '../reservation/codes';
import { daysLabel, monthDay } from '../reservation/seoul';
import type { Item, Loan } from './api';
import { PENDING_LABEL } from '../ui/words';

export const LOAN_STATES: Record<Loan['state'], string> = {
  PENDING: PENDING_LABEL,
  RESERVED: '확정',
  OUT: '대여 중',
  OVERDUE: '반납 늦음',
  RETURNED: '반납함',
  REJECTED: '거절됨',
  CANCELED: '취소됨',
};

/** 거절 · 취소 이유. 연습 공간과 말이 다른 것만 바꾼다 */
export const LOAN_END_REASONS: Record<EndReason, string> = {
  ...END_REASONS,
  OVERLAPPED: '같은 날짜의 다른 예약이 확정됐어요',
  EXPIRED: '시작일까지 승인되지 않았어요',
  CANCELED_BY_OWNER: '빌리는 사람이 취소했어요',
  RESOURCE_DELETED: '물품이 지워졌어요',
  MEMBER_LEFT: '빌리는 사람이 동아리를 나갔어요',
};

/** 서버와 같은 규칙 (시작일 · 반납일 포함) */
export const MAX_DAYS_AHEAD = 30;
export const MAX_LOAN_DAYS = 14;

export const periodOf = (loan: Pick<Loan, 'startsOn' | 'returnsOn'>) => daysLabel(loan.startsOn, loan.returnsOn);

/** '보관 장소 …\n대여 장소 …'. 없으면 빈 글 */
export const placesOf = (item: Item) => [item.storagePlace && `보관 장소 ${item.storagePlace}`, item.pickupPlace && `대여 장소 ${item.pickupPlace}`].filter(Boolean).join('\n');

/** 빌려 간 것만 말한다. 있는 물품은 아무것도 붙이지 않는다 */
export function currentOf(item: Item): string | undefined {
  if (!item.current) return undefined;
  const { borrower, returnsOn, overdue } = item.current;
  return `${personName(borrower)}님이 ${overdue ? '아직 반납하지 않았어요' : `${monthDay(returnsOn)}까지 빌려 갔어요`}`;
}
