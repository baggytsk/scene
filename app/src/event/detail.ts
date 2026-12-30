import { deviceIsNotSeoul, monthDay } from '../reservation/seoul';
import type { EventDetail } from './api';
import { isClass, isShow, manageStatus, priceLabel, priceNoteLabel } from './codes';

/** 행사 상세의 규칙. 앱 화면(screens/EventScreen.tsx)과 웹 화면(EventScreen.web.tsx)이 같이 쓴다 */

/** 화면 제목 */
export const detailTitle = (e: EventDetail) => (isClass(e.kinds) ? '클래스 상세' : '행사 상세');

/** 마지막 회차까지 끝났나. 끝난 행사는 댓글 · 좋아요를 새로 달 수 없고 읽기와 거두기만 된다 */
export const ended = (e: Pick<EventDetail, 'lastEndsAt'>) => Date.parse(e.lastEndsAt) <= Date.now();

/** 외부 신청이 끝났나. 날짜 없이 마감됐다고만 적힌 행사도 있다. 신청 방식이 검수 중이면 마감만 먼저 와 있을 수 있어 방식도 본다 */
export const externalClosed = (e: EventDetail) => e.applyMethod === 'EXTERNAL' && (!!e.source?.details?.closed || (!!e.externalClosesAt && Date.parse(e.externalClosesAt) <= Date.now()));

/** 상세에서 평소와 다른 상태만. 마감은 신청 마감 칸에 있다 */
export function badgeOf(e: EventDetail): string | undefined {
  if (e.status === 'CANCELED') return '취소된 행사';
  if (e.status !== 'PUBLISHED') return manageStatus(e.status).split(',')[0];
  return Date.parse(e.lastEndsAt) <= Date.now() ? '지난 행사' : undefined;
}

/** 지금 이 행사에 신청할 수 있나. 화면 아래 버튼은 이것으로 정한다 */
export type ApplyStep = 'NONE' | 'ENDED' | 'EXTERNAL' | 'EXTERNAL_CLOSED' | 'MINE' | 'OPEN' | keyof typeof CLOSED_LABELS;

export function applyStep(e: EventDetail): ApplyStep {
  if (e.status !== 'PUBLISHED') return 'NONE';
  if (Date.parse(e.lastEndsAt) <= Date.now()) return 'ENDED';
  if (e.applyMethod === 'EXTERNAL') return externalClosed(e) ? 'EXTERNAL_CLOSED' : 'EXTERNAL';
  if (e.applyMethod === 'ONSITE' || !e.apply) return 'NONE';
  return e.apply.mine ? 'MINE' : e.apply.state;
}

/** 구경만 하는 행사 (모은 행사에 '신청 없음'으로 적힌 것) */
export const noApply = (e: Pick<EventDetail, 'source'>) => e.source?.details?.applyVia?.join() === '신청 없음';

/** 지금 원데이로 신청할 수 있나. 서버가 마감 뒤에는 거짓을 주지만, 화면을 열어 둔 사이에 마감됐을 수 있다 */
export const oneDayOpen = (e: EventDetail) => e.oneDay === true && !badgeOf(e) && !['EXTERNAL_CLOSED', 'CLOSED', 'FULL'].includes(applyStep(e));

/** '내가 신청했어요'를 켜고 끌 수 있나: 앱 밖에서 신청하는, 안 끝난 행사. 취소됐거나 신청이 없어진 행사는 켜 둔 것을 끌 수만 있다. 앞 서버의 응답에는 appliedMark가 없고, 그때는 켤 수 없다 */
export const canMark = (e: EventDetail) =>
  typeof e.appliedMark === 'boolean' && e.applyMethod === 'EXTERNAL' && Date.parse(e.lastEndsAt) > Date.now() && (e.appliedMark || (e.status === 'PUBLISHED' && !noApply(e)));

/** 신청이라고 읽나, 예매라고 읽나 */
export const applyWord = (e: Pick<EventDetail, 'kinds'>) => (isShow(e.kinds) ? '예매' : '신청');

export const MARK = {
  label: (e: EventDetail) => `내가 ${applyWord(e)}했어요`,
  sub: (e: EventDetail) => `${applyWord(e)}했다면 표시해 주세요. 나만 볼 수 있어요`,
  /** 켠 뒤에 */
  edit: (e: EventDetail) => `${applyWord(e)} 정보 고치기`,
  editWhere: (e: EventDetail) => `${applyWord(e)}한 곳에서`,
} as const;

/** 앱 안 신청을 받지 않는 까닭 */
export const CLOSED_LABELS = { PREPARING: '신청 준비 중이에요', CLOSED: '신청 마감', FULL: '정원이 모두 찼어요' } as const;

/** 신청을 취소하기 전에 묻는 말 (confirm에 그대로 넘긴다) */
export const cancelQuestion = (paid: boolean) =>
  ['신청을 취소할까요?', `${paid ? '환불은 주최자에게 직접 받아야 해요. ' : ''}자리가 다른 사람에게 넘어갈 수 있고, 한 행사에는 세 번까지만 신청할 수 있어요.`, '취소하기'] as const;

/** 참가비 한 줄. 모은 행사는 원본에 적힌 글을 원 단위로 */
export function feeOf(e: EventDetail): string {
  const tickets = e.apply?.tickets ?? [];
  return e.source?.priceNote ? priceNoteLabel(e.source.priceNote) : !e.paid ? '무료' : tickets.length ? tickets.map((t) => `${t.name} ${priceLabel(t.price)}`).join(', ') : '유료';
}

/** 정리한 행사와 시각에 대한 안내 */
export const noteLines = (e: EventDetail): string[] =>
  [
    e.source && `SCENE이 공개된 게시물을 보고 정리한 행사예요. ${monthDay(e.source.checkedOn)}에 확인했어요. 바뀔 수 있으니 신청 전에 원본을 확인해 주세요.`,
    deviceIsNotSeoul() && '시각은 모두 서울 시각이에요.',
  ].filter((v): v is string => !!v);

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
