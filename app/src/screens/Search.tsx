import { router, useLocalSearchParams } from 'expo-router';
import { Fragment, useEffect, useRef, useState } from 'react';
import { ScrollView, View } from 'react-native';
import { messageOf } from '../api/errors';
import { useMe } from '../auth/session';
import { isWeb } from '../auth/tokens';
import { useClubSearch, useMyClubs } from '../club/api';
import { ALL_GENRE_CLUBS, REGIONS } from '../club/codes';
import { useAppliedEvents, useEventSearch, type EventCard } from '../event/api';
import { tabOfKinds } from '../event/codes';
import { EventLine } from '../event/ExploreRow';
import { clearRecent, recentSearches, rememberSearch } from '../search/recent';
import { ListLoading, More } from '../ui/blocks';
import { Avatar, Badge, Button, ChipGroup, Empty, ErrorState, HeaderAction, Note, Row, Screen, SearchField, Section, Text, goBack, useDebounced, useTopGap } from '../ui/kit';
import { color, space, type } from '../ui/tokens';

/** 행사가 아래로 밀리지 않게 동아리는 몇 개만 */
const MAX_CLUBS = 5;
/** 서버: 동아리 이름 30자 · 행사 50자 */
const MAX_LENGTH = 30;
/** 한 글자는 거의 모두와 맞아 찾지 않는다 (FN-39) */
const MIN_LENGTH = 2;

/** S-12 전체 검색. only=events면 행사와 클래스만 (탐색 탭의 검색, S-21C). 검색어는 주소에 남겨 웹에서 새로고침해도 그대로 */
export default function Search() {
  const params = useLocalSearchParams<{ only?: string; q?: string }>();
  const top = useTopGap();
  const onlyEvents = params.only === 'events';
  const me = useMe();
  const [text, setText] = useState(params.q ?? '');
  const [recent, setRecent] = useState<string[]>([]);
  const typed = text.trim();
  const short = [...typed].length < MIN_LENGTH;
  const settled = useDebounced(typed);
  const q = [...settled].length < MIN_LENGTH ? '' : settled;
  useEffect(() => {
    void recentSearches().then(setRecent);
  }, []);
  // 주소는 웹에서만 쓸모가 있다. 앱에서 바꾸면 그사이 열린 다른 화면의 값을 건드릴 수 있다
  const written = useRef(params.q ?? '');
  useEffect(() => {
    if (!isWeb) return;
    written.current = q;
    router.setParams({ q: q || undefined });
  }, [q]);
  // 웹 헤더의 검색 칸은 주소만 바꾼다. 여기서 쓴 값이 아니면 입력 칸에 옮긴다
  useEffect(() => {
    const now = params.q ?? '';
    if (!isWeb || now === written.current) return;
    written.current = now;
    setText(now);
  }, [params.q]);

  const clubs = useClubSearch({ q }, !onlyEvents && q !== '');
  const events = useEventSearch(q);
  const mine = new Set(useMyClubs(!!me.data).data?.items?.filter((c) => c.status === 'ACTIVE').map((c) => c.clubId));
  const applied = new Set(useAppliedEvents(!!me.data).map((e) => e.eventId));

  const remember = () => {
    if (short) return;
    void rememberSearch(typed).then(recentSearches).then(setRecent);
  };
  const open = (go: () => void) => {
    remember();
    go();
  };

  // 한쪽이 실패해도 찾은 쪽은 보인다. 실패한 쪽의 앞 결과는 다른 검색어의 것이라 쓰지 않는다
  const clubsFailed = !onlyEvents && clubs.isError;
  const foundClubs = onlyEvents || clubsFailed ? [] : (clubs.data?.pages[0]?.items ?? []);
  const found = events.isError ? [] : (events.data?.items ?? []);
  const lessons = found.filter((e) => tabOfKinds(e.kinds) === 'class');
  const shows = found.filter((e) => tabOfKinds(e.kinds) === 'event');
  // 글자를 치는 동안의 앞 결과로 '없어요'라고 하지 않는다
  const waiting = typed !== settled || events.isPending || events.isPlaceholderData || (!onlyEvents && (clubs.isPending || clubs.isPlaceholderData));
  const any = foundClubs.length + found.length > 0;
  const allFailed = events.isError && (onlyEvents || clubsFailed);
  const retry = () => {
    if (events.isError) void events.refetch();
    if (clubsFailed) void clubs.refetch();
  };

  const eventRows = (title: string, rows: EventCard[]) =>
    rows.length ? (
      <View>
        <Section large title={title} />
        {rows.map((e) => (
          <EventLine key={e.eventId} place event={e} applied={applied.has(e.eventId)} onOpen={remember} />
        ))}
      </View>
    ) : null;

  return (
    <Screen>
      <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.md, paddingTop: top }}>
        <View style={{ flex: 1 }}>
          <SearchField
            autoFocus
            value={text}
            onChangeText={setText}
            onSubmitEditing={remember}
            maxLength={MAX_LENGTH}
            placeholder={onlyEvents ? '행사 이름, 장르, 장소' : '행사, 동아리, 학교, 장르'}
            accessibilityLabel={onlyEvents ? '행사 검색' : '행사, 동아리 검색'}
          />
        </View>
        <HeaderAction label="취소" onPress={() => goBack()} />
      </View>
      <ScrollView keyboardShouldPersistTaps="handled" keyboardDismissMode="on-drag" showsVerticalScrollIndicator={false} contentContainerStyle={{ gap: space.sm, paddingBottom: space.xxl }}>
        {recent.length && !typed ? (
          <View style={{ gap: space.sm, paddingVertical: space.sm }}>
            <View style={{ flexDirection: 'row', justifyContent: 'space-between' }}>
              <Text style={[type.caption, { color: color.sub }]}>최근 검색</Text>
              <More label="모두 지우기" onPress={() => void clearRecent().then(() => setRecent([]))} />
            </View>
            <ChipGroup options={recent.map((r) => ({ value: r, label: r }))} selected={[]} onPick={setText} />
          </View>
        ) : null}
        {!typed ? (
          recent.length ? null : <Note>{onlyEvents ? '행사 이름, 주최, 장소나 장르, 형태, 지역으로 찾을 수 있어요.' : '행사와 동아리를 이름, 학교, 장르, 지역으로 찾을 수 있어요.'}</Note>
        ) : short ? (
          <Note>2글자 이상 입력해 주세요</Note>
        ) : allFailed && !waiting ? (
          <ErrorState title="검색하지 못했어요" message={messageOf(events.error)} onRetry={retry} />
        ) : !any && waiting ? (
          <ListLoading what="검색 결과를" />
        ) : !any && !events.isError && !clubsFailed ? (
          <Empty
            title="검색 결과가 없어요"
            action={<Button variant="secondary" label="검색어 지우기" onPress={() => setText('')} />}
          >
            다른 검색어로 찾아보세요
          </Empty>
        ) : (
          <>
            {foundClubs.length ? (
              <View>
                <Section
                  large
                  title="동아리"
                  right={foundClubs.length > MAX_CLUBS ? <More label="더보기" onPress={() => open(() => router.push(`/clubs?q=${encodeURIComponent(q)}`))} /> : undefined}
                />
                {foundClubs.slice(0, MAX_CLUBS).map((c, i, rows) => (
                  <Fragment key={c.clubId}>
                    {c.byAllGenres && !rows[i - 1]?.byAllGenres ? <Section title={ALL_GENRE_CLUBS} /> : null}
                    <Row
                      left={<Avatar uri={c.coverPhoto?.thumbUrl} name={c.name} />}
                      title={c.name}
                      sub={c.school?.name ?? REGIONS[c.region]}
                      right={mine.has(c.clubId) ? <Badge label="가입됨" /> : undefined}
                      onPress={() => open(() => router.push(`/clubs/${c.clubId}`))}
                    />
                  </Fragment>
                ))}
              </View>
            ) : null}
            {eventRows('행사', shows)}
            {eventRows('클래스', lessons)}
            {found.length && events.data?.truncated ? <Note>결과가 많아 일부만 보여요. 검색어를 더 자세히 적어 주세요.</Note> : null}
            {!waiting && (events.isError || clubsFailed) ? (
              <ErrorState title={events.isError ? '행사를 찾지 못했어요' : '동아리를 찾지 못했어요'} message={messageOf(events.isError ? events.error : clubs.error)} onRetry={retry} />
            ) : null}
          </>
        )}
      </ScrollView>
    </Screen>
  );
}
