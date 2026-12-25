import { router } from 'expo-router';
import { REGIONS } from '../club/codes';
import { monthDay, seoulDate } from '../reservation/seoul';
import { DateTile } from '../ui/blocks';
import { Badge, Row } from '../ui/kit';
import type { EventCard } from './api';
import { cardWhen, clockOf } from './when';

/** 동아리 화면의 행사 한 줄. date: 이 줄이 놓인 날 (여러 날 행사면 시작일을 함께 보인다) */
export function EventRow({ event, date }: { event: EventCard; date: string }) {
  const started = seoulDate(event.startsAt);
  const when = event.weekly ? cardWhen(event) : started === date ? clockOf(event) : `${monthDay(started)}부터`;
  return (
    <Row
      left={<DateTile date={date} />}
      title={event.title}
      sub={`${when}, ${REGIONS[event.region]} ${event.placeName}`}
      right={event.status === 'CANCELED' ? <Badge label="취소됨" /> : undefined}
      onPress={() => router.push(`/events/${event.eventId}`)}
    />
  );
}
