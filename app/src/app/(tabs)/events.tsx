import { router, useFocusEffect, useLocalSearchParams } from 'expo-router';
import { useCallback, useEffect, useMemo, useState, type ReactNode } from 'react';
import { ActivityIndicator, Pressable, ScrollView, SectionList, View } from 'react-native';
import { messageOf } from '../../api/errors';
import { loginThenReturn } from '../../auth/returnTo';
import { useMe } from '../../auth/session';
import { AREAS, GENRES } from '../../club/codes';
import { useAppliedEvents, useEventList, useEventWindow, type EventCard, type EventFilter } from '../../event/api';
import { EVENT_KINDS } from '../../event/codes';
import { EventRow } from '../../event/EventRow';
import { NO_FILTER, filterOf, filterQuery, type FilterParams } from '../../event/filter';
import { GRID_DAYS, MonthGrid, gridStart } from '../../event/MonthGrid';
import { Bell } from '../../notification/Bell';
import { addDays, dayLabel, monthOf, seoulDate, todaySeoul } from '../../reservation/seoul';
import { ListLoading } from '../../ui/blocks';
import { Button, Chip, Empty, ErrorState, Icon, IconButton, Loading, Note, Screen, Section, Segmented, TopBar } from '../../ui/kit';
import { color, radius, size, space } from '../../ui/tokens';

const MODES = [
  { value: 'calendar', label: '캘린더' },
  { value: 'list', label: '목록' },
] as const;

/** S-20 · S-21 행사 탭. 비로그인도 본다 */
export default function Events() {
  const me = useMe();
  const [mode, setMode] = useState<'calendar' | 'list'>('calendar');
  // 필터는 주소에 둔다 (필터 화면이 고른 값을 들고 이리로 돌아온다)
  const filter = filterOf(useLocalSearchParams<FilterParams>());
  const setFilter = (next: EventFilter) => router.setParams({ kinds: next.kinds.join(), genres: next.genres.join(), areas: next.areas.join() });
  const [today, setToday] = useState(todaySeoul());
  const mine = useAppliedEvents(!!me.data);
  const applied = new Set(mine.map((a) => a.event.eventId));
  // 켜 둔 채 자정이 지나도 오늘이 맞게
  useFocusEffect(useCallback(() => setToday(todaySeoul()), []));

  const register = () => (me.data ? router.push('/events/new') : loginThenReturn('/events/new'));
  const chosen = [
    ...filter.kinds.map((k) => ({ key: k, label: EVENT_KINDS[k], drop: () => setFilter({ ...filter, kinds: filter.kinds.filter((x) => x !== k) }) })),
    ...filter.genres.map((g) => ({ key: g, label: GENRES[g], drop: () => setFilter({ ...filter, genres: filter.genres.filter((x) => x !== g) }) })),
    ...filter.areas.map((a) => ({ key: `area-${a}`, label: AREAS[a].label, drop: () => setFilter({ ...filter, areas: filter.areas.filter((x) => x !== a) }) })),
  ];
  const empty = (none: string) =>
    chosen.length ? (
      <Empty title="조건에 맞는 행사가 없어요" action={<Button variant="secondary" label="필터 초기화" onPress={() => setFilter(NO_FILTER)} />}>
        필터를 바꾸거나 초기화해 보세요.
      </Empty>
    ) : (
      <Empty title={none} action={<Button label="행사 등록하기" onPress={register} />}>
        새 행사를 등록하면 여기에 보여요.
      </Empty>
    );

  return (
    <Screen>
      <TopBar
        brand
        title="SCENE."
        right={
          <>
            <IconButton icon="search" name="행사 검색" onPress={() => router.push('/search?only=events')} />
            {me.data ? <Bell /> : null}
            <Pressable
              accessibilityRole="button"
              accessibilityLabel="행사 등록"
              onPress={register}
              hitSlop={4}
              style={{ width: size.touch, height: size.touch, borderRadius: radius.pill, backgroundColor: color.primary, alignItems: 'center', justifyContent: 'center' }}
            >
              <Icon name="plus" size={size.iconSm} color={color.onPrimary} />
            </Pressable>
          </>
        }
      />
      <Segmented options={MODES} value={mode} onChange={setMode} />
      <View style={{ flexDirection: 'row', flexWrap: 'wrap', columnGap: space.sm, rowGap: 6 }}>
        <Chip icon="filter" label="필터" onPress={() => router.push(`/events/filter?${filterQuery(filter)}`)} />
        {chosen.map((c) => (
          <Chip key={c.key} on removable label={c.label} name={`${c.label} 필터 빼기`} onPress={c.drop} />
        ))}
      </View>
      {mode === 'calendar' ? <Calendar today={today} filter={filter} applied={applied} /> : <List today={today} filter={filter} applied={applied} empty={empty} />}
    </Screen>
  );
}

type Part = { today: string; filter: EventFilter; applied: Set<string>; empty: (none: string) => ReactNode };

/** 행사가 걸친 서울 날짜들 ([from, to) 안에서만). 끝 0시는 그 전날까지 */
function daysOf(event: EventCard, from: string, to: string): string[] {
  const last = seoulDate(new Date(Date.parse(event.endsAt) - 1).toISOString());
  const days: string[] = [];
  let day = seoulDate(event.startsAt);
  if (day < from) day = from;
  for (; day <= last && day < to; day = addDays(day, 1)) {
    days.push(day);
  }
  return days;
}

function Calendar({ today, filter, applied }: Omit<Part, 'empty'>) {
  const [month, setMonth] = useState(monthOf(today));
  const [selected, setSelected] = useState(today);
  const from = gridStart(month);
  const events = useEventWindow(from, GRID_DAYS, filter);

  const byDay = useMemo(() => {
    const map = new Map<string, EventCard[]>();
    for (const event of events.data?.items ?? []) {
      for (const day of daysOf(event, from, addDays(from, GRID_DAYS))) {
        map.set(day, [...(map.get(day) ?? []), event]);
      }
    }
    return map;
  }, [events.data, from]);

  const changeMonth = (next: string) => {
    setMonth(next);
    setSelected(monthOf(today) === next ? today : next);
  };
  const monthEmpty = ![...byDay.keys()].some((day) => monthOf(day) === month);
  const here = byDay.get(selected) ?? [];
  // 달을 넘기는 동안의 앞 달 결과로 '없어요'라고 하지 않는다
  const settled = events.data && !events.isPlaceholderData;
  if (events.isError && !events.data) {
    return <ErrorState title="행사를 불러오지 못했어요" message={messageOf(events.error)} onRetry={() => events.refetch()} />;
  }
  return (
    <ScrollView contentContainerStyle={{ gap: space.md, paddingBottom: space.xxl }}>
      <MonthGrid month={month} selected={selected} today={today} count={(day) => byDay.get(day)?.length ?? 0} marked={(day) => !!byDay.get(day)?.some((e) => applied.has(e.eventId))} onMonth={changeMonth} onSelect={setSelected} />
      {events.isError ? (
        <ErrorState title="행사를 불러오지 못했어요" message={messageOf(events.error)} onRetry={() => events.refetch()} />
      ) : !settled ? (
        <ActivityIndicator color={color.sub} />
      ) : monthEmpty ? (
        <Note>{filter.kinds.length || filter.genres.length || filter.areas.length ? '이 달에는 필터에 맞는 행사가 없어요' : '이 달에는 행사가 없어요'}</Note>
      ) : (
        <View>
          <Section title={dayLabel(selected)} />
          {here.map((event) => (
            <EventRow key={event.eventId} event={event} date={selected} applied={applied.has(event.eventId)} />
          ))}
          {here.length ? null : <Note>이 날은 행사가 없어요</Note>}
        </View>
      )}
      {events.data?.truncated ? <Note>행사가 많아 일부만 보여요. 필터로 좁혀 주세요.</Note> : null}
    </ScrollView>
  );
}

function List({ today, filter, applied, empty }: Part) {
  const list = useEventList(today, filter, true);
  const sections = useMemo(() => {
    const seen = new Set<string>();
    const map = new Map<string, EventCard[]>();
    for (const event of list.data?.pages.flatMap((p) => p.items) ?? []) {
      // 창 경계를 걸친 행사는 두 창에 모두 온다
      if (seen.has(event.eventId)) continue;
      seen.add(event.eventId);
      const start = seoulDate(event.startsAt);
      const day = start < today ? today : start;
      map.set(day, [...(map.get(day) ?? []), event]);
    }
    return [...map].sort(([a], [b]) => (a < b ? -1 : 1)).map(([day, data]) => ({ day, data }));
  }, [list.data, today]);

  // 앞 창이 비었어도 뒤에 행사가 있으면 이어서 부른다 (빈 목록은 끝에 닿는 일이 없다)
  const { hasNextPage, isFetching, fetchNextPage } = list;
  const skip = sections.length === 0 && hasNextPage && !isFetching;
  useEffect(() => {
    if (skip) void fetchNextPage();
  }, [skip, fetchNextPage]);

  if (list.isPending) return <ListLoading what="행사를" left="square" />;
  if (list.isError) return <ErrorState title="행사를 불러오지 못했어요" message={messageOf(list.error)} onRetry={() => list.refetch()} />;
  return (
    <SectionList
      sections={sections}
      keyExtractor={(event) => event.eventId}
      stickySectionHeadersEnabled={false}
      renderSectionHeader={({ section }) => <Section title={dayLabel(section.day)} />}
      renderItem={({ item, section }) => <EventRow poster event={item} date={section.day} applied={applied.has(item.eventId)} />}
      onEndReached={() => list.hasNextPage && !list.isFetchingNextPage && list.fetchNextPage()}
      ListEmptyComponent={list.hasNextPage ? <Loading /> : <>{empty('아직 행사가 없어요')}</>}
      ListFooterComponent={list.isFetchingNextPage ? <ActivityIndicator color={color.sub} /> : undefined}
      refreshing={list.isRefetching && !list.isFetchingNextPage}
      onRefresh={() => list.refetch()}
    />
  );
}
