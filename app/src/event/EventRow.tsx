import { router } from 'expo-router';
import { REGIONS } from '../club/codes';
import { dayLabel, monthDay, seoulDate } from '../reservation/seoul';
import { DateTile } from '../ui/blocks';
import { Avatar, Badge, Row, Text } from '../ui/kit';
import { color, type } from '../ui/tokens';
import type { EventCard } from './api';
import { isInstagram, openLink } from './codes';
import { clockOf } from './when';

/** 내 신청에서 온 행사는 지역 · 형태 · 출처가 없다 */
type EventLine = Pick<EventCard, 'eventId' | 'title' | 'startsAt' | 'placeName' | 'status' | 'posterThumbnailUrl'> & Partial<Pick<EventCard, 'region' | 'kind' | 'source'>>;

/**
 * 행사 한 줄. date: 이 줄이 놓인 날 (여러 날 행사면 시작일을 함께 보인다).
 * 모은 행사는 포스터 줄에 출처를 함께 보인다.
 * poster면 왼쪽에 포스터(없으면 이니셜), 아니면 날짜 칸. dated면 둘째 줄에 날짜도 적는다 (날짜 묶음 밖)
 */
export function EventRow({ event, date, applied, poster, dated, onOpen }: { event: EventLine; date: string; applied?: boolean; poster?: boolean; dated?: boolean; onOpen?: () => void }) {
  const started = seoulDate(event.startsAt);
  const when = dated ? `${dayLabel(started)} ${clockOf(event)}` : started === date ? clockOf(event) : `${monthDay(started)}부터`;
  return (
    <Row
      left={poster ? <Avatar square uri={event.posterThumbnailUrl} name={event.title} /> : <DateTile date={date} />}
      title={event.title}
      sub={`${when}, ${event.region ? `${REGIONS[event.region]} ` : ''}${event.placeName}`}
      foot={
        poster && event.source?.url ? (
          <Text accessibilityRole="link" suppressHighlighting onPress={() => openLink(event.source?.url)} style={[type.tiny, { color: color.sub, alignSelf: 'flex-start', textDecorationLine: 'underline' }]}>
            {isInstagram(event.source.url) ? '출처 인스타그램' : '출처 원본'}
          </Text>
        ) : undefined
      }
      right={event.status === 'CANCELED' ? <Badge label="취소됨" tone="danger" /> : applied ? <Badge label="신청완료" tone="strong" /> : undefined}
      onPress={() => {
        onOpen?.();
        router.push(`/events/${event.eventId}`);
      }}
    />
  );
}
