import { router } from 'expo-router';
import { useEffect, useState } from 'react';
import { FlatList, ScrollView, View, useWindowDimensions } from 'react-native';
import { messageOf } from '../api/errors';
import { loginThenReturn } from '../auth/returnTo';
import { useMe } from '../auth/session';
import { isWeb } from '../auth/tokens';
import { Finished, ListLoading } from '../ui/blocks';
import { Button, Chip, ErrorState, FAB_SPACE, FloatingButton, Header, Note, SearchField, Section, useDebounced } from '../ui/kit';
import { space } from '../ui/tokens';
import { useClubSearch, useMyClubs, type ClubSummary, type School } from './api';
import { ClubRow, recruitBadge } from './ClubRow';
import { ALL_GENRE_CLUBS, REGIONS, regionCodes, type Region } from './codes';
import { SchoolPicker } from './SchoolPicker';

/** 웹에서 한 번에 보여 주는 수 */
const PAGE = 20;

const SORTS = [
  { value: 'default', label: '기본순' },
  { value: 'name', label: '이름순' },
  { value: 'members', label: '부원 많은 순' },
] as const;

type Sort = (typeof SORTS)[number]['value'];

/** S-30 동아리 찾기. 웹은 가입한 동아리, 모집 중인 동아리, 나머지 순서의 한 목록이다 */
export function ClubFinder({ initial = '' }: { initial?: string }) {
  const me = useMe();
  const [q, setQ] = useState(initial);
  const [school, setSchool] = useState<School | undefined>();
  const [region, setRegion] = useState<Region | undefined>();
  const [picking, setPicking] = useState(false);
  const [showRegions, setShowRegions] = useState(false);
  const [sort, setSort] = useState<Sort>('default');
  const [shown, setShown] = useState(PAGE);
  const word = useDebounced(q.trim());
  const search = useClubSearch({ q: word, school, region });
  const { hasNextPage, isFetching, isError, fetchNextPage } = search;
  // 웹은 받은 목록을 여기서 줄 세우므로 끝까지 받은 뒤에 그린다 (서버는 최근 활동 순으로 20개씩 준다)
  const reading = isWeb && hasNextPage && !isError;
  useEffect(() => {
    if (reading && !isFetching) void fetchNextPage();
  }, [reading, isFetching, fetchNextPage]);
  const windowWidth = useWindowDimensions().width;
  const columns = isWeb && windowWidth > 1023 ? 2 : 1;
  const mine = useMyClubs(isWeb && me.data?.status === 'ACTIVE');
  const joined = new Set((mine.data?.items ?? []).filter((c) => c.status === 'ACTIVE').map((c) => c.clubId));
  const found = search.data?.pages.flatMap((p) => p.items ?? []) ?? [];
  const clubs = isWeb ? sortClubs(found, sort, joined) : found;
  const visible = isWeb ? clubs.slice(0, shown) : clubs;
  useEffect(() => {
    setShown(PAGE);
  }, [word, school, region, sort]);

  const create = () => (me.data ? router.push('/clubs/new') : loginThenReturn('/clubs/new'));
  // 웹 게스트에게는 만들기 버튼을 보여주지 않는다. 로그인한 뒤 동아리 찾기에서 시작한다
  const guest = isWeb && !me.data && !me.isPending;

  const reset = () => {
    setQ('');
    setSchool(undefined);
    setRegion(undefined);
  };

  return (
    <View style={{ flex: 1, gap: space.md, marginHorizontal: -space.page, paddingHorizontal: space.page }}>
      <Header title="동아리 찾기" />
      <SearchField
        value={q}
        onChangeText={setQ}
        placeholder="동아리 이름, 학교, 장르 검색"
        accessibilityLabel="동아리 이름, 학교, 장르 검색"
      />
      <View style={{ flexDirection: 'row', gap: 8, flexWrap: 'wrap' }}>
        <Chip label={school?.name ?? '학교'} name={school ? `${school.name} 빼기` : undefined} removable={!!school} on={!!school} onPress={() => (school ? setSchool(undefined) : setPicking(true))} />
        <Chip
          label={region ? REGIONS[region] : '지역'}
          name={region ? `${REGIONS[region]} 빼기` : undefined}
          removable={!!region}
          on={!!region}
          onPress={() => (region ? setRegion(undefined) : setShowRegions((v) => !v))}
        />
      </View>
      {isWeb ? (
        <View style={{ flexDirection: 'row', gap: 8, flexWrap: 'wrap' }}>
          {SORTS.map((s) => (
            <Chip key={s.value} label={s.label} on={sort === s.value} onPress={() => setSort(s.value)} />
          ))}
        </View>
      ) : null}
      {showRegions && !region ? (
        <ScrollView horizontal showsHorizontalScrollIndicator={false} contentContainerStyle={{ gap: 6 }} style={{ flexGrow: 0 }}>
          {regionCodes.map((code) => (
            <Chip
              key={code}
              label={REGIONS[code]}
              onPress={() => {
                setRegion(code);
                setShowRegions(false);
              }}
            />
          ))}
        </ScrollView>
      ) : null}
      {search.isPending || reading ? (
        <ListLoading what="동아리를" left="round" />
      ) : search.isError ? (
        <ErrorState title="동아리를 불러오지 못했어요" message={messageOf(search.error)} onRetry={() => void search.refetch()} />
      ) : (
      <FlatList
        style={{ flex: 1 }}
        contentContainerStyle={{ paddingBottom: FAB_SPACE }}
        data={toRows(visible, columns)}
        keyExtractor={(row) => row.clubs[0].clubId}
        renderItem={({ item: row }) => (
          <View>
            {row.title ? <Section title={row.title} /> : null}
            <View style={{ flexDirection: 'row', gap: space.xl }}>
              {row.clubs.map((c) => (
                <View key={c.clubId} style={{ flex: 1, minWidth: 0 }}>
                  <ClubRow
                    name={c.name}
                    photo={c.coverPhoto?.thumbUrl}
                    sub={`${c.school?.name ?? REGIONS[c.region]}, 부원 ${c.memberCount}명`}
                    {...(isWeb && joined.has(c.clubId) ? { badge: '가입됨' } : recruitBadge(c))}
                    onPress={() => router.push(`/clubs/${c.clubId}`)}
                  />
                </View>
              ))}
              {row.clubs.length < columns ? <View style={{ flex: 1 }} /> : null}
            </View>
          </View>
        )}
        onEndReached={isWeb ? undefined : () => hasNextPage && !search.isFetchingNextPage && fetchNextPage()}
        ListFooterComponent={
          isWeb ? (
            visible.length < clubs.length ? (
              <Button variant="secondary" label="더보기" onPress={() => setShown((n) => n + PAGE)} />
            ) : visible.length ? (
              <Note>마지막 동아리예요.</Note>
            ) : undefined
          ) : undefined
        }
        onEndReachedThreshold={0.5}
        ListEmptyComponent={
          <Finished
            icon="search"
            title="찾는 동아리가 없어요"
            action={
              <>
                {q || school || region ? <Button variant="secondary" label="검색어 지우기" onPress={reset} /> : null}
                {guest ? null : <Button variant="plain" label="동아리 직접 만들기" onPress={create} />}
              </>
            }
          >
            검색어를 바꿔보세요.
          </Finished>
        }
        keyboardShouldPersistTaps="handled"
      />
      )}
      {guest ? null : <FloatingButton label="동아리 만들기" onPress={create} />}
      <SchoolPicker
        visible={picking}
        onClose={() => setPicking(false)}
        onPick={(s) => {
          setSchool(s);
          setPicking(false);
        }}
      />
    </View>
  );
}

/** 화면의 한 줄씩. 장르로 찾으면 올장르라서 맞은 동아리를 이름 붙인 묶음으로 뒤에 둔다 */
function toRows(clubs: ClubSummary[], columns: number): { title?: string; clubs: ClubSummary[] }[] {
  return [false, true].flatMap((all) => {
    const group = clubs.filter((c) => !!c.byAllGenres === all);
    return Array.from({ length: Math.ceil(group.length / columns) }, (_, i) => ({
      title: all && i === 0 ? ALL_GENRE_CLUBS : undefined,
      clubs: group.slice(i * columns, (i + 1) * columns),
    }));
  });
}

/** 기본순은 가입한 동아리, 모집 중인 동아리, 나머지 순서이고 그 안에서는 서버 순서. 다른 정렬은 가입 우선을 풀고 동점이면 이름순이다. 어느 정렬이든 올장르라서 맞은 동아리는 뒤에 둔다 */
function sortClubs(clubs: ClubSummary[], sort: Sort, joined: Set<string>): ClubSummary[] {
  const rank = (c: ClubSummary) => (joined.has(c.clubId) ? 0 : c.recruiting ? 1 : 2);
  return clubs
    .map((club, index) => ({ club, index }))
    .sort((a, b) => {
      if (!!a.club.byAllGenres !== !!b.club.byAllGenres) return a.club.byAllGenres ? 1 : -1;
      if (sort === 'name') return a.club.name.localeCompare(b.club.name, 'ko') || a.index - b.index;
      if (sort === 'members') return b.club.memberCount - a.club.memberCount || a.club.name.localeCompare(b.club.name, 'ko') || a.index - b.index;
      return rank(a.club) - rank(b.club) || a.index - b.index;
    })
    .map(({ club }) => club);
}
