import { router } from 'expo-router';
import { REGIONS } from '../club/codes';
import { dayLabel, seoulDate, timeLabel } from '../reservation/seoul';
import { Badge, Row } from '../ui/kit';
import type { EventCard } from './api';
import { EVENT_KINDS } from './codes';

/** 목록 · 캘린더의 행사 한 줄. date: 이 줄이 놓인 날 (여러 날 행사면 시작일을 함께 보인다) */
export function EventRow({ event, date, applied }: { event: EventCard; date: string; applied?: boolean }) {
  const started = seoulDate(event.startsAt);
  const when = started === date ? timeLabel(event.startsAt) : `${dayLabel(started)}부터`;
  const sub = [when, EVENT_KINDS[event.kind], `${REGIONS[event.region]} ${event.placeName}`].join(' · ');
  return (
    <Row
      title={event.title}
      sub={sub}
      right={event.status === 'CANCELED' ? <Badge label="취소됨" tone="danger" /> : applied ? <Badge label="신청함" tone="strong" /> : event.paid ? <Badge label="유료" /> : undefined}
      onPress={() => router.push(`/events/${event.eventId}`)}
    />
  );
}
