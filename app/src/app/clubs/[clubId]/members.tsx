import { router } from 'expo-router';
import { useMemo, useState } from 'react';
import { SectionList } from 'react-native';
import { messageOf } from '../../../api/errors';
import { useMembers, type Member } from '../../../club/api';
import { useManaged } from '../../../club/manage';
import { GENRES } from '../../../club/codes';
import { cohortText, genresText, memberName, memberRole, roleName } from '../../../club/members';
import { ListLoading } from '../../../ui/blocks';
import { Avatar, Button, Empty, ErrorState, Header, IconButton, InfoRow, Row, Screen, SearchField, Section } from '../../../ui/kit';
import { space } from '../../../ui/tokens';

/** S-40 부원 목록. 서버 순서(소유자 → 역할 만든 순 → 닉네임)대로 역할로 묶는다. 실명은 권한자 응답에만 온다. 누르면 권한자는 관리, 다른 부원은 프로필 */
export default function Members() {
  const { clubId, perms } = useManaged();
  const members = useMembers(clubId);
  const manager = perms.has('MEMBER_MANAGE');
  const [q, setQ] = useState('');
  const [searching, setSearching] = useState(false);
  const toggleSearch = () => {
    setSearching((v) => !v);
    setQ('');
  };

  const sections = useMemo(() => {
    const word = q.trim().toLowerCase();
    const list = (members.data?.items ?? []).filter((m) => !word || [m.nickname, m.realName, memberRole(m), cohortText(m.cohort), ...m.genres.map((g) => GENRES[g])].some((v) => v?.toLowerCase().includes(word)));
    const groups = new Map<string, { title: string; data: Member[] }>();
    for (const m of list) {
      // 소유자는 운영진 묶음의 맨 앞에, 매니저는 이름이 달라도 한 묶음
      const key = m.owner || m.role.staff ? 'staff' : m.role.manager ? 'manager' : m.role.roleId;
      const group = groups.get(key) ?? { title: key === 'staff' ? '운영진' : key === 'manager' ? '매니저' : roleName(m.role), data: [] };
      group.data.push(m);
      groups.set(key, group);
    }
    const rank = (key: string) => (key === 'staff' ? 0 : key === 'manager' ? 1 : 2);
    return [...groups].sort(([a], [b]) => rank(a) - rank(b)).map(([, g]) => g).map((g) => ({ ...g, title: `${g.title} ${g.data.length}명` }));
  }, [members.data, q]);

  return (
    <Screen>
      <Header title="부원" right={<IconButton icon={searching ? 'close' : 'search'} name={searching ? '검색 닫기' : '부원 검색'} onPress={toggleSearch} />} />
      {searching ? <SearchField autoFocus value={q} onChangeText={setQ} placeholder="닉네임, 역할, 기수, 장르 검색" accessibilityLabel="부원 검색" /> : null}
      {members.isPending ? (
        <ListLoading what="부원을" left="round" />
      ) : !members.data ? (
        <ErrorState message={messageOf(members.error)} onRetry={() => void members.refetch()} />
      ) : (
        <SectionList
          sections={sections}
          keyExtractor={(m) => m.userId}
          renderSectionHeader={({ section }) => <Section title={section.title} />}
          renderItem={({ item }) => (
            <Row
              left={<Avatar uri={item.profilePhotoThumbUrl} name={item.nickname} />}
              title={memberName(item)}
              sub={[memberRole(item), cohortText(item.cohort), genresText(item)].filter(Boolean).join(', ')}
              onPress={() => router.push(manager ? `/clubs/${clubId}/manage/member/${item.userId}` : `/clubs/${clubId}/member/${item.userId}`)}
            />
          )}
          ListEmptyComponent={
            <Empty title="찾는 부원이 없어요" action={<Button variant="secondary" label="검색 초기화하기" onPress={() => setQ('')} />}>
              닉네임, 역할, 기수, 장르를 다시 확인해 보세요.
            </Empty>
          }
          ListFooterComponent={manager && !q ? <InfoRow label="지난 부원" onPress={() => router.push(`/clubs/${clubId}/manage/past`)} /> : undefined}
          contentContainerStyle={{ paddingBottom: space.xxl }}
          stickySectionHeadersEnabled={false}
          keyboardShouldPersistTaps="handled"
          refreshing={members.isRefetching}
          onRefresh={() => void members.refetch()}
        />
      )}
    </Screen>
  );
}
