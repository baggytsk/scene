import { ApiError } from '../api/errors';
import type { components } from '../api/schema';
import { addDays, dayLabel, label, rangeLabel, seoulDate, todaySeoul } from '../reservation/seoul';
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
  return first === last ? `${dayLabel(first)} 종일` : `${dayLabel(first)} ~ ${dayLabel(last)}`;
}

/** '방금' · '5분 전' · '3시간 전' · '어제' · '12월 16일' (서울 날짜) */
export function ago(iso: string, now = Date.now()): string {
  const minutes = Math.floor((now - Date.parse(iso)) / 60_000);
  if (minutes < 1) return '방금';
  if (minutes < 60) return `${minutes}분 전`;
  const date = seoulDate(iso);
  const today = todaySeoul(now);
  if (date === today) return `${Math.floor(minutes / 60)}시간 전`;
  if (date === addDays(today, -1)) return '어제';
  const [y, m, d] = date.split('-').map(Number);
  return y === Number(today.slice(0, 4)) ? `${m}월 ${d}일` : `${y}년 ${m}월 ${d}일`;
}

/** 목록 둘째 줄. '고정 공지 · 댓글 12' · '배기 · 1시간 전 · 댓글 8' */
export function postSub(p: PostSummary): string {
  const comments = p.commentCount ? `댓글 ${p.commentCount}` : undefined;
  const who = p.pinned ? ['고정 공지'] : [p.kind === 'NOTICE' ? '공지' : undefined, authorName(p.author), ago(p.createdAt)];
  return [...who, comments].filter(Boolean).join(' · ');
}

/** 지워졌거나 없는 글 (주소가 잘못돼도 같다) */
export const isGone = (error: unknown) => error instanceof ApiError && [400, 404].includes(error.problem.status);
