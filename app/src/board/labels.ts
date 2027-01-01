import { ApiError } from '../api/errors';
import type { components } from '../api/schema';
import { addDays, ago, dayLabel, daysLabel, label, rangeLabel, seoulDate, timeLabel } from '../reservation/seoul';
import type { PostSchedule, PostSummary } from './api';

/** 나간 · 강퇴된 · 탈퇴한 사람은 서버가 이름을 주지 않는다 */
export const authorName = (author: components['schemas']['PostAuthor']) => (author.left ? '(탈퇴한 부원)' : (author.nickname ?? ''));

/** '12/20(토) ~ 12/22(월)' · '12/20(토) 19:00 ~ 21:00'. 종일의 끝은 마지막 날 다음 날 0시로 온다 */
export function scheduleLabel(s: PostSchedule): string {
  if (!s.allDay) {
    return s.endsAt ? rangeLabel(s.startsAt, s.endsAt) : label(s.startsAt);
  }
  const first = seoulDate(s.startsAt);
  const last = s.endsAt ? addDays(seoulDate(s.endsAt), -1) : first;
  return first === last ? `${dayLabel(first)} 종일` : daysLabel(first, last);
}

/** 날짜를 따로 적은 줄의 시각: '19:00 – 22:00' · '종일'. 여러 날이면 끝까지 적는다 */
export function clockLabel(s: PostSchedule): string {
  const day = seoulDate(s.startsAt);
  const last = s.endsAt ? seoulDate(s.endsAt) : day;
  if (s.allDay) return !s.endsAt || addDays(last, -1) === day ? '종일' : scheduleLabel(s);
  if (!s.endsAt) return timeLabel(s.startsAt);
  return last === day ? `${timeLabel(s.startsAt)} – ${timeLabel(s.endsAt)}` : scheduleLabel(s);
}

/** 목록 둘째 줄. '고정 공지 · 댓글 12' · '배기 · 1시간 전 · 댓글 8' */
export function postSub(p: PostSummary): string {
  const comments = p.commentCount ? `댓글 ${p.commentCount}개` : undefined;
  const who = p.pinned ? ['고정 공지'] : [p.kind === 'NOTICE' ? '공지' : p.category?.name, authorName(p.author), ago(p.createdAt)];
  return [...who, comments].filter(Boolean).join(', ');
}

/** 지워졌거나 없는 글 (주소가 잘못돼도 같다) */
export const isGone = (error: unknown) => error instanceof ApiError && [400, 404].includes(error.problem.status);
