import { router, useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { AREA_OPTIONS, EVENT_GENRE_OPTIONS } from '../../club/codes';
import { useEventWindow } from '../../event/api';
import { EVENT_KINDS, TAB_KINDS, type EventKind } from '../../event/codes';
import { NO_FILTER, filterOf, filterQuery, tabOf, toggled, withTab, type FilterParams } from '../../event/filter';
import { GRID_DAYS } from '../../event/MonthGrid';
import { todaySeoul } from '../../reservation/seoul';
import { Button, ChipGroup, Header, HeaderAction, Note, Screen, Section } from '../../ui/kit';
import { space } from '../../ui/tokens';

/** S-28 필터: 형태 · 장르 · 지역 여러 개. 버튼을 눌러야 바뀐다 */
export default function Filter() {
  const params = useLocalSearchParams<FilterParams>();
  const tab = tabOf(params);
  const [draft, setDraft] = useState(filterOf(params));
  const kinds: { value: EventKind | 'ALL'; label: string }[] = [{ value: 'ALL', label: '전체' }, ...TAB_KINDS[tab].map((value) => ({ value, label: EVENT_KINDS[value] }))];
  // 앞으로 6주(한 번에 부를 수 있는 가장 긴 기간)의 건수
  const found = useEventWindow(todaySeoul(), GRID_DAYS, withTab(draft, tab));
  const count = found.data && !found.isPlaceholderData ? `${found.data.items.length}${found.data.truncated ? '+' : ''}건 적용` : '적용';
  return (
    <Screen bar footer={<Button label={count} onPress={() => router.dismissTo(`/events?${filterQuery(draft, tab)}`)} />}>
      <Header title="필터" right={<HeaderAction label="초기화" onPress={() => setDraft(NO_FILTER)} />} />
      <ScrollView showsVerticalScrollIndicator={false} contentContainerStyle={{ gap: space.sm, paddingBottom: space.xxl }}>
        <View>
          <Section title={tab === 'class' ? '구분' : '형태'} />
          <ChipGroup
            options={kinds}
            selected={draft.kinds.length ? draft.kinds : ['ALL']}
            onPick={(k) => setDraft((d) => ({ ...d, kinds: k === 'ALL' ? [] : toggled(d.kinds, k) }))}
          />
        </View>
        <View>
          <Section title="장르" />
          <Note>고른 장르와 함께 올장르 행사도 보여요.</Note>
          <ChipGroup options={EVENT_GENRE_OPTIONS} selected={draft.genres} onPick={(g) => setDraft((d) => ({ ...d, genres: toggled(d.genres, g) }))} />
        </View>
        <View>
          <Section title="지역" />
          <ChipGroup options={AREA_OPTIONS} selected={draft.areas} onPick={(a) => setDraft((d) => ({ ...d, areas: toggled(d.areas, a) }))} />
        </View>
      </ScrollView>
    </Screen>
  );
}
