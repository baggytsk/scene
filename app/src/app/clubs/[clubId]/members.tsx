import { router } from 'expo-router';
import { PENDING_LABEL, RESET_SEARCH } from '../../../ui/words';
import { useMemo, useState } from 'react';
import { Pressable, SectionList, View, useWindowDimensions } from 'react-native';
import { isWeb } from '../../../auth/tokens';
import { messageOf } from '../../../api/errors';
import { useApplicants, useKnowsNewFields, useMembers, type Member } from '../../../club/api';
import { useManaged } from '../../../club/manage';
import { GENRES } from '../../../club/codes';
import { cohortText, genresText, memberName, memberRole, roleName } from '../../../club/members';
import { Finished, ListLoading, MenuRow } from '../../../ui/blocks';
import { Avatar, Button, ErrorState, Header, IconButton, Row, Screen, SearchField, Section, Text } from '../../../ui/kit';
import { color, space, type } from '../../../ui/tokens'; 

/** S-40 부원 목록. 서버 순서(소유자 → 역할 만든 순 → 닉네임)대로 역할로 묶는다. 실명은 권한자 응답에만 온다. 누르면 권한자는 관리, 다른 부원은 프로필 */
export default function Members() {
  const { clubId, perms } = useManaged();
  const members = useMembers(clubId);
  const manager = perms.has('MEMBER_MANAGE');
  const applicants = useApplicants(clubId, manager).data?.items?.length ?? 0;
  const knowsPast = useKnowsNewFields(clubId, manager);
  const windowWidth = useWindowDimensions().width;
  const table = isWeb && windowWidth > 1023;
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
      // 소유자는 운영진 묶음에. 매니저는 이름이 저마다라 한 묶음으로 따로 센다
      const key = m.owner || m.role.staff ? 'staff' : m.role.manager ? 'manager' : m.role.roleId;
      const group = groups.get(key) ?? { title: roleName(m.role), data: [] };
      group.data.push(m);
      groups.set(key, group);
    }
    const staff = groups.get('staff');
    const managers = groups.get('manager');
    // 묶음 이름은 동아리가 정한 운영진 역할의 이름
    const staffRole = list.find((m) => m.role.staff)?.role;
    const rest = [...groups].filter(([key]) => key !== 'staff' && key !== 'manager').map(([, g]) => g);
    return [...(staff ? [{ ...staff, title: staffRole ? roleName(staffRole) : '운영진' }] : []), ...(managers ? [{ ...managers, title: '매니저' }] : []), ...rest].map((g) => ({ ...g, title: `${g.title} ${g.data.length}명` }));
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
          renderItem={({ item }) =>
            table ? (
              <Pressable accessibilityRole="button" accessibilityLabel={`${memberName(item)}, ${memberRole(item)}`} onPress={() => router.push(manager ? `/clubs/${clubId}/manage/member/${item.userId}` : `/clubs/${clubId}/member/${item.userId}`)} style={({ pressed }) => [{ flexDirection: 'row', alignItems: 'center', gap: space.md, minHeight: 56, paddingVertical: space.sm, borderBottomWidth: 1, borderBottomColor: color.line }, pressed && { opacity: 0.7 }]}>
                <View style={{ flex: 1.2, minWidth: 0, flexDirection: 'row', alignItems: 'center', gap: space.md }}>
                  <Avatar uri={item.profilePhotoThumbUrl} name={item.nickname} size={40} />
                  <Text style={[type.bodyStrong, { flex: 1, minWidth: 0 }]} numberOfLines={1}>{memberName(item)}</Text>
                </View>
                <Text style={[type.caption, { flex: 1, minWidth: 0, color: color.sub }]} numberOfLines={1}>{memberRole(item)}</Text>
                <Text style={[type.caption, { width: 64, color: color.sub }]} numberOfLines={1}>{cohortText(item.cohort) ?? ''}</Text>
                <Text style={[type.caption, { flex: 1, minWidth: 0, color: color.sub }]} numberOfLines={1}>{genresText(item)}</Text>
                <Text style={[type.captionStrong, { width: 64, textAlign: 'right', color: color.subStrong }]}>상세 보기</Text>
              </Pressable>
            ) : (
              <Row
                plain
                subLines={2}
                left={<Avatar uri={item.profilePhotoThumbUrl} name={item.nickname} size={44} />}
                title={memberName(item)}
                sub={[memberRole(item), cohortText(item.cohort), genresText(item)].filter(Boolean).join(', ')}
                onPress={() => router.push(manager ? `/clubs/${clubId}/manage/member/${item.userId}` : `/clubs/${clubId}/member/${item.userId}`)}
              />
            )
          }
          ListHeaderComponent={
            <View>
              {applicants && !q ? <MenuRow last icon="alert" title="가입 신청" badge={`${PENDING_LABEL} ${applicants}건`} tone="strong" onPress={() => router.push(`/clubs/${clubId}/manage/applications`)} /> : null}
              {table ? (
                <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.md, minHeight: 40, borderBottomWidth: 1, borderBottomColor: color.lineStrong }}>
                  <Text style={[type.captionStrong, { flex: 1.2, minWidth: 0, color: color.sub }]}>닉네임</Text>
                  <Text style={[type.captionStrong, { flex: 1, minWidth: 0, color: color.sub }]}>역할</Text>
                  <Text style={[type.captionStrong, { width: 64, color: color.sub }]}>기수</Text>
                  <Text style={[type.captionStrong, { flex: 1, minWidth: 0, color: color.sub }]}>주 장르</Text>
                  <Text style={[type.captionStrong, { width: 64, textAlign: 'right', color: color.sub }]}>상세</Text>
                </View>
              ) : null}
            </View>
          } 
          ListEmptyComponent={
            <Finished icon="club" title="찾는 부원이 없어요" action={<Button variant="secondary" label={RESET_SEARCH} onPress={() => setQ('')} />}>
              닉네임, 역할, 기수, 장르를 다시 확인해 보세요.
            </Finished>
          }
          ListFooterComponent={manager && knowsPast ? <MenuRow last icon="club" title="지난 부원" sub="운영진과 부원 관리 권한자만 볼 수 있어요" onPress={() => router.push(`/clubs/${clubId}/manage/past`)} /> : undefined}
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
