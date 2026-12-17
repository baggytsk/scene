import type { Href } from 'expo-router';

/**
 * 서버가 준 갈 곳 → 앱 화면. 경로는 앱이 정한다 (서버는 종류 + 공개 ID만 준다).
 * clubId는 동아리 안 대상에만 있다 (행사 · 검수 목록은 없음)
 */
export type Target = {
  kind: string;
  clubId?: string;
  reservationId?: string;
  recurrenceId?: string;
  postId?: string;
  eventId?: string;
};

/** 모르는 종류(새 서버 · 옛 앱)나 갈 곳이 없으면 알림함 */
export function hrefOf(target: Target | null | undefined): Href {
  if (!target) {
    return '/notifications';
  }
  // 행사 화면(EVENT) · 검수 목록(ADMIN_REVIEWS)은 앱 묶음 4에서 경로를 채운다. 그때까지 알림함
  if (!target.clubId) {
    return '/notifications';
  }
  switch (target.kind) {
    case 'CLUB':
      return `/clubs/${target.clubId}`;
    case 'CLUB_APPLICATIONS':
      return `/clubs/${target.clubId}/manage/applications`;
    case 'RESERVATION':
      return target.reservationId
        ? `/clubs/${target.clubId}/reservations/${target.reservationId}`
        : `/clubs/${target.clubId}/reservations`;
    case 'RESERVATION_REQUESTS':
      return `/clubs/${target.clubId}/reservations/requests`;
    // 정기 예약 담당자는 승인 권한이 없을 수 있어(목록은 권한자 전용) 예약 홈
    case 'RECURRENCE':
      return `/clubs/${target.clubId}/reservations`;
    default:
      return '/notifications';
  }
}

/** 푸시 data에서 갈 곳을 꺼낸다 (모양이 다르면 없음) */
export function targetOfPush(data: unknown): Target | null {
  const target = (data as { target?: unknown } | null)?.target as Partial<Target> | undefined;
  if (!target || typeof target.kind !== 'string') {
    return null;
  }
  return target as Target;
}
