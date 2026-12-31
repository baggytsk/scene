import { router } from 'expo-router';
import { useState } from 'react';
import { Image, Pressable, StyleSheet, View } from 'react-native';
import { REGIONS } from '../club/codes';
import { timeLabel } from '../reservation/seoul';
import { Badge, Icon, Text, useStacked, type IconName } from '../ui/kit';
import { color, radius, size, space, type } from '../ui/tokens';
import type { AppliedEvent } from './api';
import { APPLIED, areaOf, badgesOf, closedAhead, firstBadge, type EventBadge } from './sections';
import { cardWhen } from './when';

/** 세로 포스터 조각. 없거나 못 불러오면 그림 아이콘 */
export function Poster({ uri, width, height, round }: { uri?: string | null; width: number; height: number; round: number }) {
  const [failed, setFailed] = useState<string>();
  const box = { width, height, borderRadius: round, borderWidth: 1, borderColor: color.lineStrong, backgroundColor: color.fill };
  return uri && uri !== failed ? (
    <Image source={{ uri }} onError={() => setFailed(uri)} accessible={false} style={box} />
  ) : (
    <View aria-hidden style={[box, { alignItems: 'center', justifyContent: 'center' }]}>
      <Icon name="image" size={size.iconXs} color={color.sub} />
    </View>
  );
}

const placeOf = (e: AppliedEvent) => ('region' in e ? `${areaOf(e, REGIONS[e.region])} ${e.placeName}` : e.placeName);

/** 탐색 목록의 한 줄: 포스터, 배지, 행사명, 일시, 장소, 스크랩한 표시. 켜고 끄기와 가격은 상세에서. 홈과 검색은 EventLine. onOpen은 열기 직전에 */
export function ExploreRow({ event: e, applied, scrapped, last, onOpen, onPress }: { event: AppliedEvent; applied?: boolean; scrapped?: boolean; /** 묶음의 마지막 줄은 선이 없다 */ last?: boolean; onOpen?: () => void; /** 주면 상세로 가지 않고 이것만 한다 (웹 오른쪽 패널에서 고르기) */ onPress?: () => void }) {
  const titleLines = useStacked() ? 2 : 1;
  const badges = 'region' in e ? badgesOf(e, applied) : [e.status === 'CANCELED' ? { label: '취소됨', tone: 'soft' as const } : APPLIED];
  const open = () => {
    if (onPress) return onPress();
    onOpen?.();
    router.push(`/events/${e.eventId}`);
  };
  return (
    <Pressable accessibilityRole="button" onPress={open} style={({ pressed }) => [styles.row, last && styles.last, pressed && { opacity: 0.7 }]}>
      <Poster uri={e.posterThumbnailUrl} width={57} height={76} round={10} />
      <View style={{ flex: 1, gap: 2 }}>
        {badges.length ? (
          <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: space.xs, paddingBottom: 3 }}>
            {badges.map((b) => (
              <Badge key={b.label} small label={b.label} tone={b.tone} />
            ))}
          </View>
        ) : null}
        <Text style={type.eventRow} numberOfLines={titleLines}>
          {e.title}
        </Text>
        <Text style={type.tinySub} numberOfLines={1}>
          {cardWhen(e)}
        </Text>
        <Text style={[type.tinySub, { color: color.subStrong }]} numberOfLines={1}>
          {placeOf(e)}
        </Text>
      </View>
      {scrapped ? <Scrapped /> : null}
    </Pressable>
  );
}

/** 홈, 검색 결과, 내 신청의 얇은 줄: 포스터, 행사명, 일시(와 장소), 오른쪽에 가장 급한 배지 하나 (plain이면 없음, mark를 주면 그것) */
export function EventLine({ event: e, applied, place, plain, mark, onOpen, onPress }: { event: AppliedEvent; mark?: EventBadge; applied?: boolean; place?: boolean; plain?: boolean; onOpen?: () => void; /** 주면 상세로 가지 않고 이것만 한다 (웹 오른쪽 패널에서 고르기) */ onPress?: () => void }) {
  const titleLines = useStacked() ? 2 : 1;
  const badge = mark ?? (plain || !('region' in e) ? undefined : firstBadge(e, applied));
  const open = () => {
    if (onPress) return onPress();
    onOpen?.();
    router.push(`/events/${e.eventId}`);
  };
  return (
    <Pressable accessibilityRole="button" onPress={open} style={({ pressed }) => [styles.line, pressed && { opacity: 0.7 }]}>
      <Poster uri={e.posterThumbnailUrl} width={size.poster} height={size.posterTall} round={10} />
      <View style={{ flex: 1, gap: 3 }}>
        <Text style={type.eventRow} numberOfLines={titleLines}>
          {e.title}
        </Text>
        <Text style={[type.rowSub, { color: color.sub }]} numberOfLines={1}>
          {place ? `${cardWhen(e)}, ${placeOf(e)}` : cardWhen(e)}
        </Text>
      </View>
      {badge ? (
        <View>
          <Badge small label={badge.label} tone={badge.tone} />
        </View>
      ) : null}
    </Pressable>
  );
}

/** 스크랩한 행사라는 표시. 누르지 못한다 */
function Scrapped() {
  return (
    <View accessible accessibilityLabel="스크랩함">
      <Icon name="scrapOn" size={18} />
    </View>
  );
}

/** 달력에서 고른 날의 한 줄: 작은 포스터, 행사명, 시각과 장소 한 줄 */
export function DayRow({ event: e, applied, scrapped, last }: { event: AppliedEvent; applied?: boolean; scrapped?: boolean; last?: boolean }) {
  const titleLines = useStacked() ? 2 : 1;
  const source = 'source' in e ? e.source : undefined;
  const place = 'region' in e ? areaOf(e, REGIONS[e.region]) : e.placeName;
  return (
    <Pressable accessibilityRole="button" onPress={() => router.push(`/events/${e.eventId}`)} style={({ pressed }) => [styles.row, { gap: space.md, paddingVertical: 10 }, last && styles.last, pressed && { opacity: 0.7 }]}>
      <Poster uri={e.posterThumbnailUrl} width={39} height={52} round={7} />
      <View style={{ flex: 1, gap: 3 }}>
        <Text style={type.dayRow} numberOfLines={titleLines}>
          {e.title}
        </Text>
        <View style={{ flexDirection: 'row', gap: 10 }}>
          <Meta icon="clock" text={source?.timeKnown === 'DATE_ONLY' ? '시간 미정' : timeLabel(e.startsAt)} />
          <Meta icon="place" text={place} shrink />
        </View>
      </View>
      {e.status === 'CANCELED' ? <Badge small tone="soft" label="취소됨" /> : applied ? <Badge small label={APPLIED.label} tone="applied" /> : closedAhead(e) ? <Badge small tone="soft" label="신청 마감" /> : null}
      {scrapped ? <Scrapped /> : null}
    </Pressable>
  );
}

function Meta({ icon, text, shrink }: { icon: IconName; text: string; shrink?: boolean }) {
  return (
    <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.xs, flexShrink: shrink ? 1 : 0 }}>
      <Icon name={icon} size={12} color={color.sub} />
      <Text style={[type.meta, { color: color.subStrong, flexShrink: 1 }]} numberOfLines={1}>
        {text}
      </Text>
    </View>
  );
}

/** 불러오는 동안의 줄 셋 */
export function RowsLoading() {
  return (
    <View accessibilityLabel="행사를 불러오고 있어요" accessibilityState={{ busy: true }}>
      {[0, 1, 2].map((i) => (
        <View key={i} style={styles.row}>
          <View style={{ width: 57, height: 76, borderRadius: 10, backgroundColor: color.fill }} />
          <View style={{ flex: 1, gap: space.sm }}>
            {(['40%', '80%', '60%'] as const).map((width) => (
              <View key={width} style={{ width, height: 14, borderRadius: 7, backgroundColor: color.fill }} />
            ))}
          </View>
        </View>
      ))}
    </View>
  );
}

const styles = StyleSheet.create({
  row: { flexDirection: 'row', alignItems: 'center', gap: space.lg, paddingVertical: space.md, borderBottomWidth: 1, borderBottomColor: color.line },
  last: { borderBottomWidth: 0 },
  line: { flexDirection: 'row', alignItems: 'center', gap: space.lg, paddingVertical: 10 },
});
