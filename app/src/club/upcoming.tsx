import { router } from 'expo-router';
import type { PostSummary } from '../board/api';
import { postSub, scheduleLabel } from '../board/labels';
import type { components } from '../api/schema';
import { Badge, Row } from '../ui/kit';

export type UpcomingItem = { key: string; kind: '공지' | '일정'; postId: string; title: string; sub: string };

/** 고정 공지 다음에 다가오는 일정. 일정이 붙은 고정 공지는 일정으로만 보인다 */
export function upcomingOf({ pinned, schedule }: { pinned: PostSummary[]; schedule: components['schemas']['ScheduleItem'][] }): UpcomingItem[] {
  const dated = new Set(schedule.map((x) => x.postId));
  return [
    ...pinned.filter((p) => !dated.has(p.postId)).map((p): UpcomingItem => ({ key: p.postId, kind: '공지', postId: p.postId, title: p.title, sub: postSub(p) })),
    ...schedule.map((x): UpcomingItem => ({ key: x.postId, kind: '일정', postId: x.postId, title: x.title, sub: [scheduleLabel(x.schedule), x.schedule.place].filter(Boolean).join(', ') })),
  ];
}

export function UpcomingRow({ clubId, item }: { clubId: string; item: UpcomingItem }) {
  return <Row title={item.title} sub={item.sub} right={<Badge label={item.kind} />} onPress={() => router.push(`/clubs/${clubId}/board/${item.postId}`)} />;
}
