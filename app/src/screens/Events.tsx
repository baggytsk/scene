import { router, useFocusEffect, useLocalSearchParams } from 'expo-router';
import { useCallback, useEffect, useMemo, useState, type ReactNode } from 'react';
import { ActivityIndicator, FlatList, Pressable, ScrollView, StyleSheet, View } from 'react-native';
import { messageOf } from '../api/errors';
import { loginThenReturn } from '../auth/returnTo';
import { useMe } from '../auth/session';
import { AREAS, GENRES } from '../club/codes';
import { useAppliedEvents, useEventList, useEventWindow, useScrapped, type AppliedEvent, type EventCard as Event, type EventFilter } from '../event/api';
import { useEventCreation } from '../event/creation';
import { EVENT_KINDS, type EventTab } from '../event/codes';
import { ClassGroup, ClassesLoading } from '../event/ClassCard';
import { byDate, classGroups, closedLast } from '../event/sections';
import { DayRow, ExploreRow, RowsLoading } from '../event/ExploreRow';
import { NO_FILTER, filterOf, filterQuery, tabOf, withTab, withoutMine, type FilterParams } from '../event/filter';
import { GRID_DAYS, MonthGrid, gridStart } from '../event/MonthGrid';
import { daysOf } from '../event/when';
import { Bell } from '../notification/Bell';
import { addDays, monthOf, todaySeoul } from '../reservation/seoul';
import { Button, Empty, ErrorState, Icon, IconButton, Loading, Note, Screen, Segmented, Text, TopBar } from '../ui/kit';
import { color, radius, size, space, type } from '../ui/tokens';

const TABS = [
  { value: 'event', label: '행사' },
  { value: 'class', label: '클래스' },
] as const;

/** 떠 있는 버튼에 마지막 줄이 가리지 않게 */
const LIST_END = 96;

/** S-20 · S-21 탐색 탭: 행사(목록 · 달력)와 클래스(목록). 비로그인도 본다 */
export default function Events() {
  const me = useMe();
  const [calendar, setCalendar] = useState(false);
  const [mineOnly, setMineOnly] = useState(false);
  // 갈래와 필터는 주소에 둔다 (필터 화면이 고른 값을 들고 이리로 돌아온다)
  const params = useLocalSearchParams<FilterParams>();
  const tab = tabOf(params);
  const filter = filterOf(params);
  const setFilter = (next: EventFilter) => router.setParams({ kinds: next.kinds.join(), genres: next.genres.join(), areas: next.areas.join() });
  const [today, setToday] = useState(todaySeoul());
  const applied = useAppliedEvents(me.data?.status === 'ACTIVE');
  const appliedIds = new Set(applied.map((e) => e.eventId));
  const scrapped = useScrapped(me.data?.status === 'ACTIVE');
  // 켜 둔 채 자정이 지나도 오늘이 맞게
  useFocusEffect(useCallback(() => setToday(todaySeoul()), []));

  const creation = useEventCreation();
  const register = () => (me.data ? router.push('/events/new') : loginThenReturn('/events/new'));
  // 내 장르 칩은 내가 고른 장르를 한꺼번에 켜고 끈다. 앞 서버의 회원 정보에는 장르가 없다
  const myGenres = me.data?.position?.genres ?? [];
  const mineOn = myGenres.length > 0 && myGenres.every((g) => filter.genres.includes(g));
  const others = withoutMine(filter.genres, myGenres);
  const chosen = [
    ...filter.kinds.map((k) => ({ key: k, label: EVENT_KINDS[k], drop: () => setFilter({ ...filter, kinds: filter.kinds.filter((x) => x !== k) }) })),
    ...(mineOn ? others : filter.genres).map((g) => ({ key: g, label: GENRES[g], drop: () => setFilter({ ...filter, genres: filter.genres.filter((x) => x !== g) }) })),
    ...filter.areas.map((a) => ({ key: `area-${a}`, label: AREAS[a].label, drop: () => setFilter({ ...filter, areas: filter.areas.filter((x) => x !== a) }) })),
  ];
  const what = tab === 'class' ? '클래스가' : '행사가';
  const empty = chosen.length || mineOn ? (
    <Empty title={`조건에 맞는 ${what} 없어요`} action={<Button label="필터 초기화" onPress={() => setFilter(NO_FILTER)} />}>
      필터를 바꾸거나 초기화하세요
    </Empty>
  ) : (
    <Empty title={`아직 ${what} 없어요`} action={creation.on ? <Button label={tab === 'class' ? '클래스 등록하기' : '행사 등록하기'} onPress={register} /> : undefined}>
      {`새 ${what} 등록되면 여기에 보여요`}
    </Empty>
  );
  const showCalendar = tab === 'event' && calendar;
  const part = { today, tab, filter: withTab(filter, tab), applied: appliedIds, scrapped, empty };

  return (
    <Screen tab explore>
      <TopBar
        brand
        tight
        title="SCENE."
        right={
          <>
            <IconButton icon="search" name="행사 검색" onPress={() => router.push('/search?only=events')} />
            <Bell />
            {creation.on ? (
              <Pressable accessibilityRole="button" accessibilityLabel="행사나 클래스 등록" onPress={register} hitSlop={4} style={({ pressed }) => [styles.plus, pressed && { opacity: 0.7 }]}>
                <Icon name="plus" color={color.onPrimary} />
              </Pressable>
            ) : null}
          </>
        }
      />
      <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.sm }}>
        <View style={{ flex: 1 }}>
          <Segmented ink options={TABS} value={tab} onChange={(next) => router.setParams({ tab: next, kinds: '' })} />
        </View>
        <Pressable accessibilityRole="button" accessibilityLabel="필터" onPress={() => router.push(`/events/filter?${filterQuery(filter, tab)}`)} hitSlop={4} style={({ pressed }) => [styles.filter, pressed && { opacity: 0.7 }]}>
          <Icon name="filter" size={18} />
        </Pressable>
      </View>
      {(chosen.length || myGenres.length) && !(showCalendar && mineOnly) ? (
        <ScrollView horizontal showsHorizontalScrollIndicator={false} style={styles.chips} contentContainerStyle={{ gap: space.sm, paddingHorizontal: space.explore }}>
          {myGenres.length ? (
            <Pressable accessibilityRole="button" accessibilityLabel="내 장르만 보기" accessibilityState={{ selected: mineOn }} onPress={() => setFilter({ ...filter, genres: mineOn ? others : [...others, ...myGenres] })} hitSlop={6} style={[styles.chip, !mineOn && styles.chipOff]}>
              <Text style={[type.tiny, mineOn && { color: color.onPrimary }]}>내 장르</Text>
            </Pressable>
          ) : null}
          {chosen.map((c) => (
            <Pressable key={c.key} accessibilityRole="button" accessibilityLabel={`${c.label} 필터 빼기`} onPress={c.drop} hitSlop={6} style={styles.chip}>
              <Text style={[type.tiny, { color: color.onPrimary }]}>{c.label}</Text>
              <Icon name="close" size={12} color={color.onPrimary} />
            </Pressable>
          ))}
        </ScrollView>
      ) : null}
      {showCalendar ? <Calendar {...part} onList={() => setCalendar(false)} mine={applied} mineOnly={mineOnly} onMineOnly={me.data ? setMineOnly : () => loginThenReturn('/events')} /> : tab === 'class' ? <Classes {...part} /> : <List {...part} />}
      {tab === 'event' ? (
        <Pressable accessibilityRole="button" accessibilityLabel={calendar ? '목록으로 보기' : '달력으로 보기'} onPress={() => setCalendar(!calendar)} style={({ pressed }) => [styles.toggle, pressed && { opacity: 0.7 }]}>
          <Icon name={calendar ? 'list' : 'events'} size={size.iconSm} color={color.onPrimary} />
        </Pressable>
      ) : null}
    </Screen>
  );
}

type Part = { today: string; tab: EventTab; filter: EventFilter; applied: Set<string>; scrapped: Set<string>; empty: ReactNode };

/** 달력과 고른 날의 행사. '내 일정만 보기'는 신청한 행사와 클래스만 (매주 하는 수업은 요일마다) */
function Calendar({ today, filter, applied, scrapped, mine, mineOnly, onMineOnly, onList }: Part & { onList: () => void; mine: AppliedEvent[]; mineOnly: boolean; onMineOnly: (on: boolean) => void }) {
  const [month, setMonth] = useState(monthOf(today));
  const [selected, setSelected] = useState(today);
  const from = gridStart(month);
  const events = useEventWindow(from, GRID_DAYS, filter);
  const past = useAppliedEvents(mineOnly, 'PAST');

  const byDay = useMemo(() => {
    const map = new Map<string, AppliedEvent[]>();
    const shown = mineOnly ? [...mine, ...past] : (events.data?.items ?? []);
    for (const event of shown) {
      for (const day of daysOf(event, from, addDays(from, GRID_DAYS))) {
        map.set(day, [...(map.get(day) ?? []), event]);
      }
    }
    for (const list of map.values()) list.sort(closedLast);
    return map;
  }, [events.data, from, mine, mineOnly, past]);

  const changeMonth = (next: string) => {
    setMonth(next);
    setSelected(monthOf(today) === next ? today : next);
  };
  const here = byDay.get(selected) ?? [];
  // 달을 넘기는 동안의 앞 달 결과로 '없어요'라고 하지 않는다
  const settled = mineOnly || (events.data && !events.isPlaceholderData);
  const isMine = (e: { eventId: string }) => mineOnly || applied.has(e.eventId);
  return (
    <ScrollView showsVerticalScrollIndicator={false} contentContainerStyle={{ flexGrow: 1, gap: space.md, paddingBottom: LIST_END }}>
      <MonthGrid
        low
        onToday={() => changeMonth(monthOf(today))}
        month={month}
        selected={selected}
        today={today}
        count={(day) => byDay.get(day)?.length ?? 0}
        marked={(day) => !!byDay.get(day)?.some(isMine)}
        onMonth={changeMonth}
        onSelect={setSelected}
        right={
          <Pressable accessibilityRole="switch" accessibilityState={{ checked: mineOnly }} onPress={() => onMineOnly(!mineOnly)} hitSlop={8} style={{ flexDirection: 'row', alignItems: 'center', gap: 7 }}>
            <Text style={[type.tiny, { color: color.sub }]}>내 일정만 보기</Text>
            <View style={[styles.track, mineOnly && { backgroundColor: color.primary, alignItems: 'flex-end' }]}>
              <View style={styles.knob} />
            </View>
          </Pressable>
        }
      />
      {!mineOnly && events.isError ? (
        <ErrorState title="행사를 불러오지 못했어요" message={messageOf(events.error)} onRetry={() => events.refetch()} />
      ) : !settled ? (
        <ActivityIndicator color={color.sub} />
      ) : here.length ? (
        <View>
          {here.map((event, i) => (
            <DayRow key={event.eventId} event={event} applied={isMine(event)} scrapped={scrapped.has(event.eventId)} last={i === here.length - 1} />
          ))}
        </View>
      ) : (
        <View style={{ alignItems: 'center', gap: space.xs, paddingTop: 20 }}>
          <Text style={[type.label, { color: color.sub }]}>{mineOnly ? '신청한 일정이 없어요' : '등록된 행사가 없어요'}</Text>
          <Pressable accessibilityRole="button" onPress={onList} style={({ pressed }) => [{ minHeight: size.touch, justifyContent: 'center', paddingHorizontal: space.md }, pressed && { opacity: 0.7 }]}>
            <Text style={type.captionStrong}>목록 보기</Text>
          </Pressable>
        </View>
      )}
      {!mineOnly && events.data?.truncated ? <Note>행사가 많아 일부만 보여요. 필터로 좁혀 주세요.</Note> : null}
    </ScrollView>
  );
}

/** 이어 부른 창을 한 목록으로. 창 경계를 걸친 행사와 매주 하는 수업은 여러 창에 온다 */
function useRows(today: string, filter: EventFilter, all?: boolean) {
  const list = useEventList(today, filter, true);
  const rows = useMemo(() => {
    const byId = new Map((list.data?.pages.flatMap((p) => p.items) ?? []).map((e) => [e.eventId, e]));
    return [...byId.values()].sort(byDate);
  }, [list.data]);
  // 앞 창이 비었어도 뒤에 행사가 있으면 이어서 부른다 (빈 목록은 끝에 닿는 일이 없다). all이면 끝까지
  const { hasNextPage, isFetching, isError, fetchNextPage } = list;
  const more = (all || rows.length === 0) && hasNextPage && !isFetching && !isError;
  useEffect(() => {
    if (more) void fetchNextPage();
  }, [more, fetchNextPage]);
  return { list, rows };
}

function List({ today, filter, applied, scrapped, empty }: Part) {
  const { list, rows } = useRows(today, filter);
  if (list.isPending) return <RowsLoading />;
  if (!list.data) return <ErrorState title="행사를 불러오지 못했어요" message={messageOf(list.error)} onRetry={() => list.refetch()} />;
  return (
    <FlatList
      data={rows}
      keyExtractor={(event) => event.eventId}
      renderItem={({ item, index }) => <ExploreRow event={item} last={index === rows.length - 1} applied={applied.has(item.eventId)} scrapped={scrapped.has(item.eventId)} />}
      showsVerticalScrollIndicator={false}
      contentContainerStyle={{ flexGrow: 1, paddingBottom: LIST_END }}
      onEndReached={() => list.hasNextPage && !list.isFetchingNextPage && list.fetchNextPage()}
      ListEmptyComponent={list.hasNextPage ? <Loading /> : <>{empty}</>}
      ListFooterComponent={list.isFetchingNextPage ? <ActivityIndicator color={color.sub} /> : undefined}
      refreshing={list.isRefetching && !list.isFetchingNextPage}
      onRefresh={() => list.refetch()}
    />
  );
}

function Classes({ today, filter, applied, scrapped, empty }: Part) {
  const { list, rows } = useRows(today, filter, true);
  if (list.isPending) return <ClassesLoading />;
  if (!list.data) return <ErrorState title="클래스를 불러오지 못했어요" message={messageOf(list.error)} onRetry={() => list.refetch()} />;
  return (
    <FlatList
      data={classGroups(rows)}
      keyExtractor={(group) => group.title}
      renderItem={({ item }) => <ClassGroup title={item.title} rows={item.data} applied={applied} scrapped={scrapped} />}
      ItemSeparatorComponent={() => <View style={styles.band} />}
      showsVerticalScrollIndicator={false}
      style={styles.wide}
      contentContainerStyle={{ flexGrow: 1, paddingHorizontal: space.explore, paddingBottom: space.xxl }}
      ListEmptyComponent={list.hasNextPage ? <Loading /> : <>{empty}</>}
      refreshing={list.isRefetching && !list.isFetchingNextPage}
      onRefresh={() => list.refetch()}
    />
  );
}

const styles = StyleSheet.create({
  plus: { width: size.touch, height: size.touch, borderRadius: radius.pill, backgroundColor: color.primary, alignItems: 'center', justifyContent: 'center' },
  filter: { width: size.filter, height: size.filter, borderRadius: radius.pill, borderWidth: 1, borderColor: color.outline, backgroundColor: color.bg, alignItems: 'center', justifyContent: 'center' },
  wide: { marginHorizontal: -space.explore },
  // 화면 끝까지 밀리게
  chips: { flexGrow: 0, flexShrink: 0, marginHorizontal: -space.explore },
  chip: { flexDirection: 'row', alignItems: 'center', gap: 5, minHeight: size.chipSm, paddingVertical: space.xs, paddingHorizontal: space.md, borderRadius: radius.pill, backgroundColor: color.primary },
  chipOff: { backgroundColor: color.bg, borderWidth: 1, borderColor: color.outline },
  band: { height: 8, marginHorizontal: -space.explore, marginVertical: 24, backgroundColor: color.fill },
  toggle: { position: 'absolute', right: space.xl, bottom: space.xl, width: size.fabRound, height: size.fabRound, borderRadius: radius.pill, backgroundColor: color.primary, alignItems: 'center', justifyContent: 'center', shadowColor: color.text, shadowOpacity: 0.22, shadowRadius: 10, shadowOffset: { width: 0, height: 6 }, elevation: 6 },
  track: { width: 36, height: 22, borderRadius: radius.pill, padding: 3, backgroundColor: color.fillStrong, alignItems: 'flex-start' },
  knob: { width: 16, height: 16, borderRadius: radius.pill, backgroundColor: color.bg },
});
