import { router } from 'expo-router';
import { useState, type ReactElement } from 'react';
import { FlatList, ScrollView, View } from 'react-native';
import { messageOf } from '../api/errors';
import { loginThenReturn } from '../auth/returnTo';
import { useMe } from '../auth/session';
import { ListLoading } from '../ui/blocks';
import { Avatar, Badge, Button, Chip, Empty, ErrorState, FAB_SPACE, FloatingButton, Row, SearchField, useDebounced } from '../ui/kit';
import { space } from '../ui/tokens';
import { useClubSearch, type ClubSummary, type School } from './api';
import { REGIONS, regionCodes, type Region } from './codes';
import { SchoolPicker } from './SchoolPicker';

/** S-30 동아리 찾기. /clubs 화면과 내 동아리 탭(소속 없음)이 같이 쓴다 */
export function ClubFinder({ header, initial = '' }: { header?: ReactElement; initial?: string }) {
  const me = useMe();
  const [q, setQ] = useState(initial);
  const [school, setSchool] = useState<School | undefined>();
  const [region, setRegion] = useState<Region | undefined>();
  const [picking, setPicking] = useState(false);
  const [showRegions, setShowRegions] = useState(false);
  const search = useClubSearch({ q: useDebounced(q.trim()), school, region });
  const clubs = search.data?.pages.flatMap((p) => p.items ?? []) ?? [];

  const create = () => (me.data ? router.push('/clubs/new') : loginThenReturn('/clubs/new'));

  const reset = () => {
    setQ('');
    setSchool(undefined);
    setRegion(undefined);
  };

  return (
    <View style={{ flex: 1, gap: space.md, marginHorizontal: -space.page, paddingHorizontal: space.page }}>
      {header}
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
      {search.isPending ? (
        <ListLoading what="동아리를" left="round" />
      ) : search.isError ? (
        <ErrorState title="동아리를 불러오지 못했어요" message={messageOf(search.error)} onRetry={() => void search.refetch()} />
      ) : (
      <FlatList
        style={{ flex: 1 }}
        contentContainerStyle={{ paddingBottom: FAB_SPACE }}
        data={clubs}
        keyExtractor={(c) => c.clubId}
        renderItem={({ item }) => <ClubRow club={item} />}
        onEndReached={() => search.hasNextPage && !search.isFetchingNextPage && search.fetchNextPage()}
        onEndReachedThreshold={0.5}
        ListEmptyComponent={
          <Empty
            title="찾는 동아리가 없어요"
            action={
              <>
                {q || school || region ? <Button variant="secondary" label="검색어 지우기" onPress={reset} /> : null}
                <Button variant="plain" label="동아리 직접 만들기" onPress={create} />
              </>
            }
          >
            검색어를 바꿔보세요.
          </Empty>
        }
        keyboardShouldPersistTaps="handled"
      />
      )}
      <FloatingButton label="동아리 만들기" onPress={create} />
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

function ClubRow({ club }: { club: ClubSummary }) {
  return (
    <Row
      title={club.name}
      sub={`${club.school?.name ?? REGIONS[club.region]}${club.smallGroup ? ', 소모임' : ''}, 부원 ${club.memberCount}명`}
      left={<Avatar uri={club.coverPhoto?.thumbUrl} name={club.name} />}
      right={club.recruiting ? undefined : <Badge label="모집 마감" />}
      onPress={() => router.push(`/clubs/${club.clubId}`)}
    />
  );
}
