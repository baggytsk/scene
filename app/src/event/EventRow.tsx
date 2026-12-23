import { router } from 'expo-router';
import { REGIONS } from '../club/codes';
import { clockLabel, monthDay, seoulDate } from '../reservation/seoul';
import { Badge, Row } from '../ui/kit';
import type { EventCard } from './api';

/** 목록 · 캘린더의 행사 한 줄. date: 이 줄이 놓인 날 (여러 날 행사면 시작일을 함께 보인다) */
export function EventRow({ event, date, applied }: { event: EventCard; date: string; applied?: boolean }) {
  const started = seoulDate(event.startsAt);
  const when = started === date ? clockLabel(event.startsAt) : `${monthDay(started)}부터`;
  return (
    <Row
      title={event.title}
      sub={[when, `${REGIONS[event.region]} ${event.placeName}`, applied ? '신청완료' : undefined].filter(Boolean).join(', ')}
      right={event.status === 'CANCELED' ? <Badge label="취소됨" tone="danger" /> : undefined}
      onPress={() => router.push(`/events/${event.eventId}`)}
    />
  );
}
