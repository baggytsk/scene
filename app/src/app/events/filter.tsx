import { router, useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { AREA_OPTIONS, GENRE_OPTIONS } from '../../club/codes';
import { useEventWindow } from '../../event/api';
import { EVENT_KINDS, kindCodes, type EventKind } from '../../event/codes';
import { NO_FILTER, filterOf, filterQuery, toggled, type FilterParams } from '../../event/filter';
import { GRID_DAYS } from '../../event/MonthGrid';
import { todaySeoul } from '../../reservation/seoul';
import { Button, ChipGroup, Header, HeaderAction, Screen, Section } from '../../ui/kit';
import { space } from '../../ui/tokens';

const KINDS: { value: EventKind | 'ALL'; label: string }[] = [{ value: 'ALL', label: '전체' }, ...kindCodes.map((value) => ({ value, label: EVENT_KINDS[value] }))];

/** S-28 필터: 형태 · 장르 · 지역 여러 개. 버튼을 눌러야 바뀐다 */
export default function Filter() {
  const [draft, setDraft] = useState(filterOf(useLocalSearchParams<FilterParams>()));
  // 앞으로 6주(한 번에 부를 수 있는 가장 긴 기간)의 건수
  const found = useEventWindow(todaySeoul(), GRID_DAYS, draft);
  const count = found.data && !found.isPlaceholderData ? `${found.data.items.length}${found.data.truncated ? '+' : ''}건 ` : '';
  return (
    <Screen footer={<Button label={count ? `앞으로 6주 행사 ${count}보기` : '행사 보기'} onPress={() => router.dismissTo(`/events?${filterQuery(draft)}`)} />}>
      <Header title="필터" right={<HeaderAction label="초기화" onPress={() => setDraft(NO_FILTER)} />} />
      <ScrollView showsVerticalScrollIndicator={false} contentContainerStyle={{ gap: space.sm, paddingBottom: space.xxl }}>
        <View>
          <Section title="형태" />
          <ChipGroup
            options={KINDS}
            selected={draft.kinds.length ? draft.kinds : ['ALL']}
            onPick={(k) => setDraft((d) => ({ ...d, kinds: k === 'ALL' ? [] : toggled(d.kinds, k) }))}
          />
        </View>
        <View>
          <Section title="장르, 여러 개 가능" />
          <ChipGroup options={GENRE_OPTIONS} selected={draft.genres} onPick={(g) => setDraft((d) => ({ ...d, genres: toggled(d.genres, g) }))} />
        </View>
        <View>
          <Section title="지역" />
          <ChipGroup options={AREA_OPTIONS} selected={draft.areas} onPick={(a) => setDraft((d) => ({ ...d, areas: toggled(d.areas, a) }))} />
        </View>
      </ScrollView>
    </Screen>
  );
}
