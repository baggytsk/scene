import { router, useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { Pressable, ScrollView, View } from 'react-native';
import { GENRES, genreCodes } from '../../club/codes';
import { useEventWindow } from '../../event/api';
import { EVENT_KINDS, kindCodes } from '../../event/codes';
import { NO_FILTER, filterOf, filterQuery, toggled } from '../../event/filter';
import { GRID_DAYS } from '../../event/MonthGrid';
import { todaySeoul } from '../../reservation/seoul';
import { Button, Header, HeaderAction, Icon, Screen, Section, Text } from '../../ui/kit';
import { color, radius, size, space, type } from '../../ui/tokens';

/** S-28 필터: 형태 · 장르 여러 개 (지역은 서버에 없다). 버튼을 눌러야 바뀐다 */
export default function Filter() {
  const [draft, setDraft] = useState(filterOf(useLocalSearchParams<{ kinds?: string; genres?: string }>()));
  // 앞으로 6주(한 번에 부를 수 있는 가장 긴 기간)의 건수
  const found = useEventWindow(todaySeoul(), GRID_DAYS, draft);
  const count = found.data && !found.isPlaceholderData ? `${found.data.items.length}${found.data.truncated ? '+' : ''}건 ` : '';
  return (
    <Screen footer={<Button label={count ? `앞으로 6주 행사 ${count}보기` : '행사 보기'} onPress={() => router.dismissTo(`/events?${filterQuery(draft)}`)} />}>
      <Header title="필터" right={<HeaderAction label="초기화" onPress={() => setDraft(NO_FILTER)} />} />
      <ScrollView showsVerticalScrollIndicator={false} contentContainerStyle={{ gap: space.sm, paddingBottom: space.xxl }}>
        <Group title="형태" codes={kindCodes} names={EVENT_KINDS} chosen={draft.kinds} onChange={(kinds) => setDraft((d) => ({ ...d, kinds }))} />
        <Group title="장르" codes={genreCodes} names={GENRES} chosen={draft.genres} onChange={(genres) => setDraft((d) => ({ ...d, genres }))} />
      </ScrollView>
    </Screen>
  );
}

function Group<T extends string>({ title, codes, names, chosen, onChange }: { title: string; codes: T[]; names: Record<T, string>; chosen: T[]; onChange: (next: T[]) => void }) {
  return (
    <View>
      <Section title={title} />
      <View style={{ flexDirection: 'row', flexWrap: 'wrap' }}>
        <Option label="전체" on={chosen.length === 0} onPress={() => onChange([])} />
        {codes.map((c) => (
          <Option key={c} label={names[c]} on={chosen.includes(c)} onPress={() => onChange(toggled(chosen, c))} />
        ))}
      </View>
    </View>
  );
}

function Option({ label, on, onPress }: { label: string; on: boolean; onPress: () => void }) {
  return (
    <Pressable accessibilityRole="checkbox" accessibilityState={{ checked: on }} onPress={onPress} style={{ width: '50%', height: size.touch, flexDirection: 'row', alignItems: 'center', gap: 10 }}>
      <View style={{ width: 22, height: 22, borderRadius: radius.pill, borderWidth: 1.5, borderColor: on ? color.primary : color.faint, backgroundColor: on ? color.primary : color.bg, alignItems: 'center', justifyContent: 'center' }}>
        {on ? <Icon name="check" size={size.iconXs} color={color.onPrimary} /> : null}
      </View>
      <Text style={on ? type.bodyStrong : [type.menu, { color: color.sub }]}>{label}</Text>
    </Pressable>
  );
}
