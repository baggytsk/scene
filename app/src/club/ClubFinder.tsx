import { router } from 'expo-router';
import { useState, type ReactElement } from 'react';
import { FlatList, Image, Pressable, ScrollView, Text, TextInput, View } from 'react-native';
import { messageOf } from '../api/errors';
import { loginThenReturn } from '../auth/returnTo';
import { useMe } from '../auth/session';
import { Button, Chip, Empty, ErrorText, colors, useDebounced } from '../ui/kit';
import { useClubSearch, type ClubSummary, type School } from './api';
import { CLUB_TYPES, GENRES, REGIONS, regionCodes, type Region } from './codes';
import { SchoolPicker } from './SchoolPicker';

/** S-30 동아리 찾기. /clubs 화면과 내 동아리 탭(소속 없음)이 같이 쓴다 */
export function ClubFinder({ header }: { header?: ReactElement }) {
  const me = useMe();
  const [q, setQ] = useState('');
  const [school, setSchool] = useState<School | undefined>();
  const [region, setRegion] = useState<Region | undefined>();
  const [picking, setPicking] = useState(false);
  const [showRegions, setShowRegions] = useState(false);
  const search = useClubSearch({ q: useDebounced(q.trim()), school, region });
  const clubs = search.data?.pages.flatMap((p) => p.items ?? []) ?? [];

  const create = () => (me.data ? router.push('/clubs/new') : loginThenReturn('/clubs/new'));

  return (
    <View style={{ flex: 1, gap: 12 }}>
      {header}
      <TextInput
        value={q}
        onChangeText={setQ}
        placeholder="동아리 이름 검색"
        accessibilityLabel="동아리 이름 검색"
        style={{ height: 44, borderWidth: 1, borderColor: colors.line, borderRadius: 8, paddingHorizontal: 12, fontSize: 16 }}
      />
      <View style={{ flexDirection: 'row', gap: 8, flexWrap: 'wrap' }}>
        <Chip label={school ? `${school.name} ✕` : '학교 ▾'} on={!!school} onPress={() => (school ? setSchool(undefined) : setPicking(true))} />
        <Chip
          label={region ? `${REGIONS[region]} ✕` : '지역 ▾'}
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
      <ErrorText>{search.error ? messageOf(search.error) : undefined}</ErrorText>
      <FlatList
        style={{ flex: 1 }}
        data={clubs}
        keyExtractor={(c) => c.clubId}
        renderItem={({ item }) => <ClubCard club={item} />}
        onEndReached={() => search.hasNextPage && !search.isFetchingNextPage && search.fetchNextPage()}
        onEndReachedThreshold={0.5}
        ListEmptyComponent={search.isPending ? <Empty>불러오는 중…</Empty> : <Empty>찾는 동아리가 없어요</Empty>}
        keyboardShouldPersistTaps="handled"
      />
      <Button variant="plain" label="+ 동아리 만들기" onPress={create} />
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

function ClubCard({ club }: { club: ClubSummary }) {
  const place = [club.school?.name ?? CLUB_TYPES[club.type], REGIONS[club.region]].join(' · ');
  return (
    <Pressable
      accessibilityRole="button"
      onPress={() => router.push(`/clubs/${club.clubId}`)}
      style={{ flexDirection: 'row', gap: 12, paddingVertical: 12, borderBottomWidth: 1, borderBottomColor: colors.line }}
    >
      {club.coverPhoto ? (
        <Image source={{ uri: club.coverPhoto.thumbUrl }} style={{ width: 56, height: 56, borderRadius: 8 }} />
      ) : (
        <View style={{ width: 56, height: 56, borderRadius: 8, backgroundColor: colors.line }} />
      )}
      <View style={{ flex: 1, gap: 2 }}>
        <Text style={{ fontSize: 16, fontWeight: '600', color: colors.text }} numberOfLines={1}>
          {club.name}
        </Text>
        <Text style={{ fontSize: 13, color: colors.sub }} numberOfLines={1}>
          {place} · 부원 {club.memberCount}명
        </Text>
        <Text style={{ fontSize: 13, color: colors.sub }} numberOfLines={1}>
          {club.recruiting ? '모집 중' : '모집 마감'}
          {club.genres.length ? ` · ${club.genres.map((g) => GENRES[g]).join(', ')}` : ''}
        </Text>
      </View>
    </Pressable>
  );
}
