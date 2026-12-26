import type { Href } from 'expo-router';

/**
 * 서버가 준 갈 곳 → 앱 화면. 경로는 앱이 정한다 (서버는 종류 + 공개 ID만 준다).
 * clubId는 동아리 안 대상에만 있다 (행사 · 검수 목록은 없음, 개인 행사도 있으므로)
 */
export type Target = {
  kind: string;
  clubId?: string;
  reservationId?: string;
  recurrenceId?: string;
  postId?: string;
  eventId?: string;
  noticeId?: string;
};

/** 모르는 종류(새 서버 · 옛 앱)나 갈 곳이 없으면 알림함 */
export function hrefOf(target: Target | null | undefined): Href {
  if (!target) {
    return '/notifications';
  }
  if (target.kind === 'EVENT') {
    return target.eventId ? `/events/${target.eventId}` : '/notifications';
  }
  if (target.kind === 'SERVICE_NOTICE') {
    return target.noticeId ? `/notices/${target.noticeId}` : '/notifications';
  }
  if (target.kind === 'ADMIN_REVIEWS') {
    return '/admin/reviews';
  }
  if (target.kind === 'ADMIN_REPORTS') {
    return '/admin/reports';
  }
  if (target.kind === 'TERMS') {
    return '/me/policies';
  }
  if (!target.clubId) {
    return '/notifications';
  }
  switch (target.kind) {
    case 'CLUB':
      return `/clubs/${target.clubId}`;
    case 'CLUB_PROFILE':
      return `/clubs/${target.clubId}/me`;
    case 'CLUB_APPLICATIONS':
      return `/clubs/${target.clubId}/manage/applications`;
    case 'RESERVATION':
      return target.reservationId
        ? `/clubs/${target.clubId}/reservations/${target.reservationId}`
        : `/clubs/${target.clubId}/reservations`;
    case 'ITEM_RESERVATION':
      return target.reservationId ? `/clubs/${target.clubId}/items/loans/${target.reservationId}` : `/clubs/${target.clubId}/items`;
    case 'RESERVATION_REQUESTS':
      return `/clubs/${target.clubId}/reservations/requests`;
    // 정기 예약 담당자는 승인 권한이 없을 수 있어(목록은 권한자 전용) 예약 홈
    case 'RECURRENCE':
      return `/clubs/${target.clubId}/reservations`;
    case 'POST':
      return target.postId ? `/clubs/${target.clubId}/board/${target.postId}` : `/clubs/${target.clubId}/board`;
    case 'CLUB_BOARD':
      return `/clubs/${target.clubId}/board`;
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
