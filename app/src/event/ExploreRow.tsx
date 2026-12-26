import { router, usePathname } from 'expo-router';
import { useState } from 'react';
import { Image, Pressable, StyleSheet, View } from 'react-native';
import { messageOf } from '../api/errors';
import { loginThenReturn } from '../auth/returnTo';
import { useMe } from '../auth/session';
import { REGIONS } from '../club/codes';
import { timeLabel } from '../reservation/seoul';
import { Badge, Icon, Text, notify, type IconName } from '../ui/kit';
import { color, radius, size, space, type } from '../ui/tokens';
import { useScrapEvent, type AppliedEvent, type EventCard } from './api';
import { areaOf, badgesOf, closedAhead } from './sections';
import { cardWhen } from './when';

/** 세로 포스터 조각. 없거나 못 불러오면 그림 아이콘 */
function Poster({ uri, width, height, round }: { uri?: string | null; width: number; height: number; round: number }) {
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

/** 탐색 목록의 한 줄: 포스터, 배지, 행사명, 일시, 장소, 스크랩. 가격은 상세에서 본다. card면 테두리가 있는 얇은 카드 (홈). onOpen은 열기 직전에 */
export function ExploreRow({ event: e, applied, scrapped, card, last, onOpen }: { event: AppliedEvent; applied?: boolean; /** 없으면 스크랩 버튼을 그리지 않는다 */ scrapped?: boolean; card?: boolean; /** 묶음의 마지막 줄은 선이 없다 */ last?: boolean; onOpen?: () => void }) {
  const badges = 'region' in e ? badgesOf(e, applied) : [{ label: e.status === 'CANCELED' ? '취소됨' : '신청완료', strong: e.status !== 'CANCELED' }];
  const open = () => {
    onOpen?.();
    router.push(`/events/${e.eventId}`);
  };
  return (
    <View style={card ? styles.card : [styles.row, last && styles.last]}>
      <Pressable accessibilityRole="button" onPress={open} style={({ pressed }) => [styles.open, card && { gap: 18 }, pressed && { opacity: 0.7 }]}>
        <Poster uri={e.posterThumbnailUrl} width={card ? 63 : 57} height={card ? 84 : 76} round={10} />
        <View style={{ flex: 1, gap: 2 }}>
          {badges.length ? (
            <View style={{ flexDirection: 'row', gap: space.xs, paddingBottom: 3 }}>
              {badges.map((b) => (
                <Badge key={b.label} small label={b.label} tone={b.strong ? 'strong' : 'default'} />
              ))}
            </View>
          ) : null}
          <Text style={card ? type.rowTitle : type.eventRow} numberOfLines={1}>
            {e.title}
          </Text>
          <Text style={card ? type.caption : type.tinySub} numberOfLines={1}>
            {cardWhen(e)}
          </Text>
          <Text style={[card ? type.caption : type.tinySub, { color: color.subStrong }]} numberOfLines={1}>
            {placeOf(e)}
          </Text>
        </View>
      </Pressable>
      {scrapped === undefined || !('region' in e) ? null : <ScrapButton event={e} on={scrapped} />}
    </View>
  );
}

/** 목록의 스크랩. 로그인하지 않았으면 로그인하고 돌아온다 */
function ScrapButton({ event: e, on }: { event: EventCard; on: boolean }) {
  const me = useMe();
  const here = usePathname();
  const scrap = useScrapEvent();
  // 취소된 행사는 새로 스크랩할 수 없다
  if (e.status === 'CANCELED' && !on) return null;
  const toggle = () => {
    if (!me.data) return loginThenReturn(here);
    scrap.mutate({ eventId: e.eventId, on: !on, card: e }, { onError: (error) => notify('다시 해 주세요', messageOf(error)) });
  };
  return (
    <Pressable accessibilityRole="button" accessibilityLabel={`${e.title} 스크랩`} accessibilityState={{ selected: on }} onPress={toggle} hitSlop={4} style={({ pressed }) => [styles.scrap, pressed && { opacity: 0.7 }]}>
      <Icon name={on ? 'scrapOn' : 'scrap'} size={size.iconSm} color={on ? color.text : color.subStrong} />
    </Pressable>
  );
}

/** 달력에서 고른 날의 한 줄: 작은 포스터, 행사명, 시각과 장소 한 줄 */
export function DayRow({ event: e, applied }: { event: AppliedEvent; applied?: boolean }) {
  const source = 'source' in e ? e.source : undefined;
  const place = 'region' in e ? areaOf(e, REGIONS[e.region]) : e.placeName;
  return (
    <Pressable accessibilityRole="button" onPress={() => router.push(`/events/${e.eventId}`)} style={({ pressed }) => [styles.row, { gap: space.md, paddingVertical: 10 }, pressed && { opacity: 0.7 }]}>
      <Poster uri={e.posterThumbnailUrl} width={39} height={52} round={7} />
      <View style={{ flex: 1, gap: 3 }}>
        <Text style={type.dayRow} numberOfLines={1}>
          {e.title}
        </Text>
        <View style={{ flexDirection: 'row', gap: 10 }}>
          <Meta icon="clock" text={source?.timeKnown === 'DATE_ONLY' ? '시간 미정' : timeLabel(e.startsAt)} />
          <Meta icon="place" text={place} shrink />
        </View>
      </View>
      {e.status === 'CANCELED' ? <Badge small label="취소됨" /> : applied ? <Badge small label="신청완료" tone="strong" /> : closedAhead(e) ? <Badge small label="신청 마감" /> : null}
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
  row: { flexDirection: 'row', alignItems: 'center', paddingVertical: space.md, borderBottomWidth: 1, borderBottomColor: color.line },
  last: { borderBottomWidth: 0 },
  card: { flexDirection: 'row', alignItems: 'center', paddingVertical: 11, paddingHorizontal: 18, marginBottom: space.md, borderRadius: 18, borderWidth: 1, borderColor: color.lineStrong, backgroundColor: color.bg },
  open: { flex: 1, flexDirection: 'row', alignItems: 'center', gap: space.lg },
  scrap: { width: size.filter, height: size.filter, marginRight: -10, alignItems: 'center', justifyContent: 'center' },
});
