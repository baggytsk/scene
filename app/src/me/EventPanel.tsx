import { router } from 'expo-router';
import { View, type ViewStyle } from 'react-native';
import type { AppliedEvent } from '../event/api';
import { Poster } from '../event/ExploreRow';
import { cardWhen } from '../event/when';
import { Badge, Button, Note, Text } from '../ui/kit';
import { color, radius, space, type } from '../ui/tokens';

/**
 * 신청 · 스크랩 목록의 오른쪽 상세 패널 (넓은 웹만).
 * 목록 줄이 이미 가진 값만 보여 주고, 자세한 내용은 행사 상세로 보낸다.
 */
export function EventPanel({ event, status, note }: { event?: AppliedEvent; status?: string; note?: string }) {
  return (
    <View
      style={
        {
          width: 320,
          flexShrink: 0,
          gap: space.md,
          padding: space.lg,
          borderWidth: 1,
          borderColor: color.lineStrong,
          borderRadius: radius.lg,
          backgroundColor: color.surface,
          position: 'sticky',
          top: 72,
        } as ViewStyle
      }
    >
      <Text style={type.caption}>행사 상세</Text>
      {event ? (
        <>
          <View style={{ flexDirection: 'row', gap: space.md, alignItems: 'flex-start' }}>
            <Poster uri={event.posterThumbnailUrl} width={57} height={76} round={10} />
            <View style={{ flex: 1, gap: space.xs }}>
              {status ? (
                <View style={{ flexDirection: 'row' }}>
                  <Badge small label={status} tone="applied" />
                </View>
              ) : null}
              <Text style={type.bodyStrong}>{event.title}</Text>
              <Text style={[type.rowSub, { color: color.sub }]}>{cardWhen(event)}</Text>
              <Text style={[type.rowSub, { color: color.sub }]}>{event.placeName}</Text>
            </View>
          </View>
          {note ? <Note>{note}</Note> : null}
          <Button variant="secondary" label="행사 상세 보기" onPress={() => router.push(`/events/${event.eventId}`)} />
        </>
      ) : (
        <Note>왼쪽 목록에서 행사를 고르면 여기에 보여요.</Note>
      )}
    </View>
  );
}
