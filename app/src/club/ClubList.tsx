import { router, useFocusEffect } from 'expo-router';
import { Fragment, useCallback, useEffect, useState } from 'react';
import { RefreshControl, ScrollView, View, useWindowDimensions } from 'react-native';
import { isWeb } from '../auth/tokens';
import { ago } from '../reservation/seoul';
import { ListLoading, MenuRow, RetryLine } from '../ui/blocks';
import { IconButton, Note, Screen, SearchField, Section, Text, TopBar, useDebounced } from '../ui/kit';
import { color, space, type } from '../ui/tokens';
import { useClubSearch, useMyClubs, type MyClub } from './api';
import { ClubRow, recruitBadge } from './ClubRow';
import { ALL_GENRE_CLUBS, clubPlace, REGIONS } from './codes';
import { newPostsText, roleOf } from './members';
import { PENDING_LABEL } from '../ui/words';

/** 다른 동아리는 여기까지. 더 보거나 거르는 것은 동아리 찾기에서 */
const MAX_OTHERS = 10;

/** S-34B 동아리 탭의 첫 화면: 내 동아리와 다른 동아리 */
export function ClubList({ items, onOpen }: { items: MyClub[]; onOpen: (clubId: string) => void }) {
  const windowWidth = useWindowDimensions().width;
  const columns = isWeb && windowWidth > 1023;
  const [q, setQ] = useState(''); 
  const word = q.trim();
  const { refetch } = useMyClubs(true);
  const search = useClubSearch({ q: useDebounced(word) });
  useFocusEffect(
    useCallback(() => {
      void refetch();
    }, [refetch]),
  );
  const lower = word.toLowerCase();
  const mine = items.filter((c) => c.status !== 'INACTIVE' && (!word || [c.name, c.school?.name].some((v) => v?.toLowerCase().includes(lower))));
  const joined = new Set(items.filter((c) => c.status !== 'INACTIVE').map((c) => c.clubId));
  const others = (search.data?.pages.flatMap((p) => p.items) ?? []).filter((c) => !joined.has(c.clubId)).slice(0, MAX_OTHERS);
  // 내 동아리를 빼고 모자라면 다음 쪽을 더 읽는다
  const { fetchNextPage } = search;
  const more = others.length < MAX_OTHERS && search.hasNextPage && !search.isFetching && !search.isError;
  useEffect(() => {
    if (more) void fetchNextPage();
  }, [more, fetchNextPage]);
  return (
    <Screen tab full>
      <TopBar title="동아리"  right={<IconButton icon="plus" name="동아리 만들기" onPress={() => router.push('/clubs/new')} />} />
      <SearchField value={q} onChangeText={setQ} placeholder="동아리 이름, 학교 검색" accessibilityLabel="동아리 이름, 학교 검색" />
      <ScrollView
        style={{ flex: 1 }}
        showsVerticalScrollIndicator={false}
        keyboardShouldPersistTaps="handled"
        keyboardDismissMode="on-drag"
        contentContainerStyle={{ gap: space.md, paddingBottom: space.page }}
        refreshControl={<RefreshControl refreshing={false} onRefresh={() => void Promise.all([refetch(), search.refetch()])} />}
      >
        <View style={columns ? { flexDirection: 'row', alignItems: 'flex-start', gap: space.xxl } : { gap: space.md }}>
        {mine.length ? (
          <View style={columns ? { flex: 1, minWidth: 0 } : undefined}>
            <Section title={mine.some((c) => c.status === 'ACTIVE') ? '가입한 동아리' : '가입 신청'} right={mine.some((c) => c.status === 'ACTIVE' && c.lastActiveAt) ? <Order /> : undefined} />
            {mine.map((c) =>
              c.status === 'PENDING' ? (
                <ClubRow key={c.clubId} name={c.name} photo={c.coverThumbUrl} sub={clubPlace(c)} badge="가입 신청 중" onPress={() => router.push(`/clubs/${c.clubId}/application`)} />
              ) : (
                <ClubRow
                  key={c.clubId}
                  name={c.name}
                  photo={c.coverThumbUrl}
                  sub={[clubPlace(c), roleOf(c), c.lastActiveAt && ago(c.lastActiveAt)].filter(Boolean).join(', ')}
                  {...(c.pendingApprovals ? { badge: `${PENDING_LABEL} ${c.pendingApprovals}건`, tone: 'strong' as const } : { badge: newPostsText(c) })}
                  onPress={() => onOpen(c.clubId)}
                />
              ),
            )}
          </View>
        ) : null}
        <View style={columns ? { flex: 1, minWidth: 0 } : undefined}>
          <Section title="다른 동아리"  right={others.some((c) => c.lastActiveAt) ? <Order /> : undefined} />
          {search.isPending ? <ListLoading what="동아리를" left="round" /> : null}
          {search.isError && !search.data ? <RetryLine what="동아리를" onRetry={() => void search.refetch()} /> : null}
          {search.data && !others.length && !search.hasNextPage ? <Note>{word ? '찾는 동아리가 없어요.' : '아직 다른 동아리가 없어요.'}</Note> : null}
          {others.map((c, i) => (
            <Fragment key={c.clubId}>
              {c.byAllGenres && !others[i - 1]?.byAllGenres ? <Section title={ALL_GENRE_CLUBS} /> : null}
              <ClubRow
                name={c.name}
                photo={c.coverPhoto?.thumbUrl}
                sub={[c.school?.name ?? REGIONS[c.region], c.lastActiveAt && ago(c.lastActiveAt)].filter(Boolean).join(', ')}
                {...recruitBadge(c)}
                onPress={() => router.push(`/clubs/${c.clubId}`)}
              />
            </Fragment>
          ))}
          <MenuRow last icon="search" title="학교, 지역으로 찾기" onPress={() => router.push(word ? { pathname: '/clubs', params: { q: word } } : '/clubs')} />
        </View>
        </View>
      </ScrollView>
    </Screen>
  );
}

function Order() {
  return <Text style={[type.tinySub, { color: color.sub }]}>최근 활동 순</Text>;
}
