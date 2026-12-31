import { isWeb } from '../auth/tokens';

/** 앱과 웹의 최종 디자인이 서로 다르게 정한 낱말. 화면마다 다시 가르지 않게 여기에만 둔다 */
export const PENDING_LABEL = isWeb ? '승인 대기 중' : '승인 대기';
export const RESET_SEARCH = isWeb ? '검색어 지우기' : '검색 초기화하기';
