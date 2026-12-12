import type { Href } from 'expo-router';

/** 서버가 준 갈 곳 → 앱 화면. 경로는 앱이 정한다 (서버는 종류 + 공개 ID만 준다) */
export type Target = {
  kind: string;
  clubId: string;
  reservationId?: string;
  recurrenceId?: string;
};

/** 모르는 종류(새 서버 · 옛 앱)나 갈 곳이 없으면 알림함 */
export function hrefOf(target: Target | null | undefined): Href {
  if (!target) {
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
    // 승인 대기 화면은 다음 묶음. 정기 예약은 담당자가 승인 권한이 없을 수 있어 예약 홈
    case 'RESERVATION_REQUESTS':
    case 'RECURRENCE':
      return `/clubs/${target.clubId}/reservations`;
    default:
      return '/notifications';
  }
}

/** 푸시 data에서 갈 곳을 꺼낸다 (모양이 다르면 없음) */
export function targetOfPush(data: unknown): Target | null {
  const target = (data as { target?: unknown } | null)?.target as Partial<Target> | undefined;
  if (!target || typeof target.kind !== 'string' || typeof target.clubId !== 'string') {
    return null;
  }
  return target as Target;
}
