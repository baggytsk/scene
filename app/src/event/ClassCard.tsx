import { router } from 'expo-router';
import { FlatList, Pressable, StyleSheet, View } from 'react-native';
import { REGIONS } from '../club/codes';
import { Badge, Icon, Text } from '../ui/kit';
import { color, radius, space, type } from '../ui/tokens';
import type { EventCard } from './api';
import { Poster } from './ExploreRow';
import { areaOf, badgesOf } from './sections';
import { cardWhen } from './when';

const WIDTH = 159;
const TALL = 212;

/** 클래스 한 묶음: 제목과 옆으로 넘기는 카드 */
export function ClassGroup({ title, rows, applied, scrapped }: { title: string; rows: EventCard[]; applied: Set<string>; scrapped: Set<string> }) {
  return (
    <View style={{ gap: space.md }}>
      <Text accessibilityRole="header" style={type.section}>
        {title}
      </Text>
      <FlatList
        horizontal
        data={rows}
        keyExtractor={(e) => e.eventId}
        renderItem={({ item }) => <ClassCard event={item} applied={applied.has(item.eventId)} scrapped={scrapped.has(item.eventId)} />}
        initialNumToRender={3}
        showsHorizontalScrollIndicator={false}
        style={{ marginHorizontal: -space.explore }}
        contentContainerStyle={{ gap: 14, paddingHorizontal: space.explore }}
      />
    </View>
  );
}

function ClassCard({ event: e, applied, scrapped }: { event: EventCard; applied: boolean; scrapped: boolean }) {
  return (
    <Pressable accessibilityRole="button" accessibilityHint={scrapped ? '스크랩한 클래스' : undefined} onPress={() => router.push(`/events/${e.eventId}`)} style={({ pressed }) => [{ width: WIDTH, gap: 3 }, pressed && { opacity: 0.7 }]}>
      <View style={{ paddingBottom: 9 }}>
        <Poster uri={e.posterThumbnailUrl} width={WIDTH} height={TALL} round={14} />
        {scrapped ? (
          <View style={styles.scrap}>
            <Icon name="scrapOn" size={16} />
          </View>
        ) : null}
      </View>
      {/* 배지가 없어도 옆 카드와 이름 높이가 맞게 한 줄을 비워 둔다 */}
      <View style={{ minHeight: 25, flexDirection: 'row', flexWrap: 'wrap', gap: space.xs, paddingBottom: 3 }}>
        {badgesOf(e, applied).map((b) => (
          <Badge key={b.label} small label={b.label} tone={b.tone} />
        ))}
      </View>
      <Text style={type.eventRow} numberOfLines={1}>
        {e.title}
      </Text>
      <Text style={type.tinySub} numberOfLines={1}>
        {cardWhen(e)}
      </Text>
      <Text style={[type.tinySub, { color: color.subStrong }]} numberOfLines={1}>
        {`${areaOf(e, REGIONS[e.region])} ${e.placeName}`}
      </Text>
    </Pressable>
  );
}

/** 불러오는 동안의 카드 */
export function ClassesLoading() {
  return (
    <View accessibilityLabel="클래스를 불러오고 있어요" accessibilityState={{ busy: true }} style={{ gap: space.md, overflow: 'hidden' }}>
      <View style={[styles.bone, { width: 120, height: 18 }]} />
      <View style={{ flexDirection: 'row', gap: 14 }}>
        {[0, 1, 2].map((i) => (
          <View key={i} style={{ width: WIDTH, gap: space.sm }}>
            <View style={[styles.bone, { height: TALL, borderRadius: 14 }]} />
            <View style={[styles.bone, { width: '80%', height: 14 }]} />
            <View style={[styles.bone, { width: '60%', height: 14 }]} />
          </View>
        ))}
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  scrap: { position: 'absolute', top: space.sm, right: space.sm, width: 28, height: 28, borderRadius: radius.pill, backgroundColor: color.bg, alignItems: 'center', justifyContent: 'center' },
  bone: { borderRadius: 7, backgroundColor: color.fill },
});
