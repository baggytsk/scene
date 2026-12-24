import { router, useLocalSearchParams } from 'expo-router';
import { useEffect, useState } from 'react';
import { ScrollView, View } from 'react-native';
import { messageOf } from '../api/errors';
import { useMe } from '../auth/session';
import { useClubSearch, useMyClubs } from '../club/api';
import { REGIONS } from '../club/codes';
import { useAppliedEvents, useEventSearch } from '../event/api';
import { EventRow } from '../event/EventRow';
import { seoulDate } from '../reservation/seoul';
import { recentSearches, rememberSearch } from '../search/recent';
import { ListLoading, More } from '../ui/blocks';
import { Avatar, Badge, Button, ChipGroup, Empty, ErrorState, HeaderAction, Note, Row, Screen, SearchField, Section, Text, goBack, useDebounced } from '../ui/kit';
import { color, space, type } from '../ui/tokens';

/** 행사가 아래로 밀리지 않게 동아리는 몇 개만 */
const MAX_CLUBS = 5;
/** 서버: 동아리 이름 30자 · 행사 50자 */
const MAX_LENGTH = 30;

/** S-12 전체 검색. only=events면 행사만 (행사 탭의 검색, S-21C) */
export default function Search() {
  const onlyEvents = useLocalSearchParams<{ only?: string }>().only === 'events';
  const me = useMe();
  const [text, setText] = useState('');
  const [recent, setRecent] = useState<string[]>([]);
  const typed = text.trim();
  const q = useDebounced(typed);
  useEffect(() => {
    void recentSearches().then(setRecent);
  }, []);

  const clubs = useClubSearch({ q }, !onlyEvents && q !== '');
  const events = useEventSearch(q);
  const mine = new Set(useMyClubs(!!me.data).data?.items?.filter((c) => c.status === 'ACTIVE').map((c) => c.clubId));
  const applied = new Set(useAppliedEvents(!!me.data).map((a) => a.event.eventId));

  const remember = () => {
    if (!typed) return;
    void rememberSearch(typed).then(recentSearches).then(setRecent);
  };
  const open = (go: () => void) => {
    remember();
    go();
  };

  const foundClubs = onlyEvents ? [] : (clubs.data?.pages[0]?.items ?? []);
  const foundEvents = events.data?.items ?? [];
  const failed = events.isError ? events : !onlyEvents && clubs.isError ? clubs : null;
  // 글자를 치는 동안의 앞 결과로 '없어요'라고 하지 않는다
  const waiting = typed !== q || events.isPending || events.isPlaceholderData || (!onlyEvents && (clubs.isPending || clubs.isPlaceholderData));
  const found = foundClubs.length + foundEvents.length > 0;

  return (
    <Screen>
      <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.md, paddingVertical: space.xs }}>
        <View style={{ flex: 1 }}>
          <SearchField
            autoFocus
            value={text}
            onChangeText={setText}
            onSubmitEditing={remember}
            maxLength={MAX_LENGTH}
            placeholder={onlyEvents ? '행사 이름, 장소' : '동아리, 행사'}
            accessibilityLabel={onlyEvents ? '행사 검색' : '동아리, 행사 검색'}
          />
        </View>
        <HeaderAction label="취소" onPress={() => goBack()} />
      </View>
      <ScrollView keyboardShouldPersistTaps="handled" keyboardDismissMode="on-drag" showsVerticalScrollIndicator={false} contentContainerStyle={{ gap: space.sm, paddingBottom: space.xxl }}>
        {recent.length && (!typed || found) ? (
          <View style={{ gap: space.sm, paddingVertical: space.sm }}>
            <Text style={[type.caption, { color: color.sub }]}>최근 검색</Text>
            <ChipGroup options={recent.map((r) => ({ value: r, label: r }))} selected={[]} onPick={setText} />
          </View>
        ) : null}
        {!typed ? (
          recent.length ? null : <Note>{onlyEvents ? '행사 이름, 장소, 주최 동아리로 찾을 수 있어요.' : '동아리 이름이나 행사 이름, 장소로 찾을 수 있어요.'}</Note>
        ) : failed && !waiting ? (
          <ErrorState title="검색하지 못했어요" message={messageOf(failed.error)} onRetry={() => void failed.refetch()} />
        ) : !found && waiting ? (
          <ListLoading what="검색 결과를" />
        ) : !found ? (
          <Empty
            title="검색 결과가 없어요"
            action={<Button variant="secondary" label="행사 둘러보기" onPress={() => router.dismissTo('/events')} />}
          >
            다른 검색어로 찾아보세요. 끝난 행사는 나오지 않아요.
          </Empty>
        ) : (
          <>
            {foundClubs.length ? (
              <View>
                <Section
                  title="동아리"
                  right={foundClubs.length > MAX_CLUBS ? <More label="더 보기" onPress={() => open(() => router.push(`/clubs?q=${encodeURIComponent(q)}`))} /> : undefined}
                />
                {foundClubs.slice(0, MAX_CLUBS).map((c) => (
                  <Row
                    key={c.clubId}
                    left={<Avatar uri={c.coverPhoto?.thumbUrl} name={c.name} />}
                    title={c.name}
                    sub={`${c.school?.name ?? REGIONS[c.region]}, 부원 ${c.memberCount}명`}
                    right={mine.has(c.clubId) ? <Badge label="가입됨" /> : c.recruiting ? undefined : <Badge label="모집 마감" />}
                    onPress={() => open(() => router.push(`/clubs/${c.clubId}`))}
                  />
                ))}
              </View>
            ) : null}
            {foundEvents.length ? (
              <View>
                <Section title="행사" />
                {foundEvents.map((e) => (
                  <EventRow key={e.eventId} poster dated event={e} date={seoulDate(e.startsAt)} applied={applied.has(e.eventId)} onOpen={remember} />
                ))}
                {events.data?.truncated ? <Note>결과가 많아 일부만 보여요. 검색어를 더 자세히 적어 주세요.</Note> : null}
              </View>
            ) : null}
          </>
        )}
      </ScrollView>
    </Screen>
  );
}
