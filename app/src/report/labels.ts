import type { components } from '../api/schema';
import { label } from '../reservation/seoul';

export type ReportReason = components['schemas']['ReportRequest']['reason'];
export type ReportTarget = components['schemas']['ReportRequest']['targetType'];
export type SuspensionLength = NonNullable<components['schemas']['ReportResolveRequest']['suspension']>;

export const REASONS: Record<ReportReason, string> = {
  SPAM: '스팸, 홍보',
  ABUSE: '욕설, 혐오',
  SEXUAL: '음란한 내용',
  IMPERSONATION: '사칭',
  PRIVACY: '개인정보 노출',
  FRAUD: '사기',
  OTHER: '기타',
};

export const TARGETS: Record<ReportTarget, string> = {
  POST: '글',
  POST_COMMENT: '댓글',
  EVENT: '행사',
  EVENT_COMMENT: '행사 댓글',
  CLUB: '동아리',
  USER: '회원',
};

export const LENGTHS: Record<SuspensionLength, string> = { DAYS_7: '7일', DAYS_30: '30일', PERMANENT: '영구' };

export const suspendedUntil = (endsAt: string | undefined) => (endsAt ? `${label(endsAt)}까지` : '영구');
