import { dDay, deviceIsNotSeoul, eventLabel, monthDay, seoulDate } from '../reservation/seoul';
import type { EventDetail } from './api';
import { isInstagram, manageStatus, priceLabel, priceNoteLabel } from './codes';

/** 행사 상세의 규칙. 앱 화면(screens/EventScreen.tsx)과 웹 화면(EventScreen.web.tsx)이 같이 쓴다 */

/** 외부 신청 마감이 지났나. 신청 방식이 검수 중이면 마감만 먼저 와 있을 수 있어 방식도 본다 */
export const externalClosed = (e: EventDetail) => e.applyMethod === 'EXTERNAL' && !!e.externalClosesAt && Date.parse(e.externalClosesAt) <= Date.now();

/** 포스터 위 배지: 취소 · 지난 행사 · 신청 마감이 먼저다 */
export function badgeOf(e: EventDetail): string | undefined {
  if (e.status === 'CANCELED') return '취소된 행사';
  if (e.status !== 'PUBLISHED') return manageStatus(e.status).split(',')[0];
  if (Date.parse(e.endsAt) <= Date.now()) return '지난 행사';
  if (externalClosed(e)) return '사전 예매 종료';
  const closesAt = e.applyMethod === 'EXTERNAL' ? e.externalClosesAt : e.apply?.closesAt;
  if (e.apply?.state === 'CLOSED' || e.apply?.state === 'FULL') return '신청 마감';
  if (closesAt) {
    const left = dDay(closesAt);
    // 일주일 안이면 남은 날, 멀면 날짜
    if (left) return `신청 마감 ${left === 'D-day' || Number(left.slice(2)) <= 7 ? left : monthDay(seoulDate(closesAt))}`;
  }
  return e.manage?.manageable ? '공개 중' : undefined;
}

/** 지금 이 행사에 신청할 수 있나. 화면 아래 버튼은 이것으로 정한다 */
export type ApplyStep = 'NONE' | 'ENDED' | 'EXTERNAL' | 'EXTERNAL_CLOSED' | 'MINE' | 'OPEN' | keyof typeof CLOSED_LABELS;

export function applyStep(e: EventDetail): ApplyStep {
  if (e.status !== 'PUBLISHED') return 'NONE';
  if (Date.parse(e.endsAt) <= Date.now()) return 'ENDED';
  if (e.applyMethod === 'EXTERNAL') return externalClosed(e) ? 'EXTERNAL_CLOSED' : 'EXTERNAL';
  if (e.applyMethod === 'ONSITE' || !e.apply) return 'NONE';
  return e.apply.mine ? 'MINE' : e.apply.state;
}

/** 앱 안 신청을 받지 않는 까닭 */
export const CLOSED_LABELS = { PREPARING: '신청 준비 중이에요', CLOSED: '신청이 마감됐어요', FULL: '정원이 모두 찼어요' } as const;

/** 신청을 취소하기 전에 묻는 말 (confirm에 그대로 넘긴다) */
export const cancelQuestion = (paid: boolean) =>
  ['신청을 취소할까요?', `${paid ? '환불은 주최자에게 직접 받아야 해요. ' : ''}자리가 다른 사람에게 넘어갈 수 있고, 한 행사에는 세 번까지만 신청할 수 있어요.`, '취소하기'] as const;

/** 참가비 한 줄. 모은 행사는 원본에 적힌 글을 원 단위로 */
export function feeOf(e: EventDetail): string {
  const tickets = e.apply?.tickets ?? [];
  return e.source?.priceNote ? priceNoteLabel(e.source.priceNote) : !e.paid ? '무료' : tickets.length ? tickets.map((t) => `${t.name} ${priceLabel(t.price)}`).join(', ') : '유료';
}

/** 정보 아래 안내 문장들 */
export function noteLines(e: EventDetail): string[] {
  const closed = e.status !== 'PUBLISHED' || Date.parse(e.endsAt) <= Date.now();
  const applyClosed = externalClosed(e);
  return [
    !closed && e.applyMethod === 'EXTERNAL' && !applyClosed && (isInstagram(e.externalUrl) ? '신청은 주최자 원본 게시물에서 해요.' : '신청은 주최자의 신청 페이지에서 해요.'),
    !closed && applyClosed && (e.onsiteAlso ? '사전 예매 종료, 현장 접수만 가능해요.' : '사전 예매가 끝났어요.'),
    !closed && e.applyMethod === 'ONSITE' && '신청은 현장에서 받아요.',
    !closed && !applyClosed && e.applyMethod !== 'ONSITE' && e.onsiteAlso && '현장에서도 신청할 수 있어요.',
    !closed && e.apply?.closesAt && e.apply.state === 'OPEN' && `신청은 ${eventLabel(e.apply.closesAt)}까지 받아요.`,
    !closed && !applyClosed && e.applyMethod === 'EXTERNAL' && e.externalClosesAt && `신청은 ${eventLabel(e.externalClosesAt)}까지 받아요.`,
    e.source && `SCENE이 공개된 게시물을 보고 정리한 행사예요. ${monthDay(e.source.checkedOn)}에 확인했어요. 바뀔 수 있으니 신청 전에 원본을 확인해 주세요.`,
    deviceIsNotSeoul() && '시각은 모두 서울 시각이에요.',
  ].filter((v): v is string => !!v);
}

/** 상세 본문에서 검수 대상 8칸만 (수정본과 견주기) */
export const fieldsOf = (e: EventDetail) => ({
  startsAt: e.startsAt,
  endsAt: e.endsAt,
  region: e.region,
  placeName: e.placeName,
  address: e.address,
  applyMethod: e.applyMethod,
  onsiteAlso: e.onsiteAlso,
  externalUrl: e.externalUrl,
});
