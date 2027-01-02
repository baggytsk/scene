import { router } from 'expo-router';
import { PENDING_LABEL, RESET_SEARCH } from '../../../ui/words';
import { useMemo, useState } from 'react';
import { Pressable, ScrollView, SectionList, View, useWindowDimensions } from 'react-native';
import { useMe } from '../../../auth/session';
import { isWeb } from '../../../auth/tokens';
import { messageOf } from '../../../api/errors';
import { covers, useApplicants, useAssignRoles, useKnowsNewFields, useMembers, useRoles, type Member, type RoleItem } from '../../../club/api';
import { useManaged } from '../../../club/manage';
import { GENRES, PERMISSIONS } from '../../../club/codes';
import { cohortText, genresText, lockedReason, memberName, memberRole, operating } from '../../../club/members';
import { Finished, ListLoading, MenuRow, RadioCard } from '../../../ui/blocks';
import { Avatar, Button, ErrorState, ErrorText, Header, HeaderAction, IconButton, Row, Screen, SearchField, Section, Sheet, Text, confirm, notify } from '../../../ui/kit';
import { Pull } from '../../../ui/Pull';
import { color, space, type } from '../../../ui/tokens';

/**
 * S-40 부원 목록. 서버 순서(정한 역할 순서 → 소유자 → 닉네임)대로 역할로 묶는다. 실명은 권한자 응답에만 온다. 누르면 권한자는 관리, 다른 부원은 프로필.
 * 권한자는 '선택'으로 이 목록에서 바로 골라 역할을 바꾼다. 한 명이라도 규칙에 걸리면 서버가 전부 거절하므로 바꿀 수 없는 부원은 흐린다
 */
export default function Members() {
  const { clubId, perms, owner } = useManaged();
  const me = useMe();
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

  const roles = useRoles(clubId, manager);
  const assign = useAssignRoles(clubId);
  const [selecting, setSelecting] = useState(false);
  const [picked, setPicked] = useState<ReadonlySet<string>>(new Set());
  const [choosing, setChoosing] = useState(false);
  const [error, setError] = useState<string>();
  const blocked = (m: Member) => lockedReason(m, { userId: me.data?.publicId, owner, perms }, roles.data?.items);
  // 고른 뒤 나갔거나 바꿀 수 없게 된 부원은 뺀다
  const chosen = (members.data?.items ?? []).filter((m) => picked.has(m.userId) && !blocked(m));
  const select = (on: boolean) => {
    setSelecting(on);
    setPicked(new Set());
    setError(undefined);
  };
  const toggle = (userId: string) =>
    setPicked((s) => {
      const next = new Set(s);
      if (!next.delete(userId)) next.add(userId);
      return next;
    });
  const change = async (role: RoleItem) => {
    setChoosing(false);
    setError(undefined);
    if (operating(role.permissions) && !(await confirm(`${chosen.length}명의 역할을 바꿀까요?`, `${chosen.length}명이 ${role.permissions.map((p) => PERMISSIONS[p]).join(', ')} 권한을 받아요.`, '바꾸기'))) return;
    try {
      const res = await assign.mutateAsync({ roleId: role.roleId, userIds: chosen.map((m) => m.userId) });
      notify(res.changed ? `${res.changed}명의 역할을 바꿨어요` : '바뀐 부원이 없어요');
      select(false);
    } catch (e) {
      setError(messageOf(e));
    }
  };

  /** 접어 둔 역할. 찾는 중에는 접힌 것도 펼쳐 결과를 보인다 */
  const [folded, setFolded] = useState<ReadonlySet<string>>(new Set());
  const fold = (roleId: string) =>
    setFolded((s) => {
      const next = new Set(s);
      if (!next.delete(roleId)) next.add(roleId);
      return next;
    });

  const sections = useMemo(() => {
    const word = q.trim().toLowerCase();
    const list = (members.data?.items ?? []).filter((m) => !word || [m.nickname, m.realName, memberRole(m), cohortText(m.cohort), ...m.genres.map((g) => GENRES[g])].some((v) => v?.toLowerCase().includes(word)));
    const groups = new Map<string, { roleId: string; title: string; data: Member[] }>();
    for (const m of list) {
      const group = groups.get(m.role.roleId) ?? { roleId: m.role.roleId, title: m.role.name, data: [] };
      group.data.push(m);
      groups.set(m.role.roleId, group);
    }
    return [...groups.values()].map((g) => {
      const open = !!word || !folded.has(g.roleId);
      return { ...g, title: `${g.title} ${g.data.length}명`, open, data: open ? g.data : [] };
    });
  }, [members.data, q, folded]);

  return (
    <Screen footer={selecting ? <Button label={chosen.length ? `${chosen.length}명 역할 바꾸기` : '역할 바꿀 부원을 골라 주세요'} onPress={() => setChoosing(true)} busy={assign.isPending} disabled={!chosen.length || !roles.data} /> : undefined}>
      <Header
        title="부원"
        right={
          <>
            <IconButton icon={searching ? 'close' : 'search'} name={searching ? '검색 닫기' : '부원 검색'} onPress={toggleSearch} />
            {manager && (members.data?.items?.length ?? 0) > 1 ? <HeaderAction label={selecting ? '취소' : '선택'} onPress={() => select(!selecting)} disabled={assign.isPending} /> : null}
          </>
        }
      />
      {searching ? <SearchField autoFocus value={q} onChangeText={setQ} placeholder="닉네임, 역할, 기수, 장르 검색" accessibilityLabel="부원 검색" /> : null}
      {selecting && roles.error && !roles.data ? (
        <View style={{ gap: space.sm }}>
          <ErrorText>{`역할을 불러오지 못했어요. ${messageOf(roles.error)}`}</ErrorText>
          <Button variant="secondary" label="다시 시도" onPress={() => void roles.refetch()} busy={roles.isRefetching} />
        </View>
      ) : null}
      <ErrorText>{error}</ErrorText>
      {members.isPending ? (
        <ListLoading what="부원을" left="round" />
      ) : !members.data ? (
        <ErrorState message={messageOf(members.error)} onRetry={() => void members.refetch()} />
      ) : (
        <SectionList
          sections={sections}
          keyExtractor={(m) => m.userId}
          renderSectionHeader={({ section }) => (
            // 역할 사이의 선. 표는 줄마다 선이 있어 접힌 역할에만 긋는다
            <View style={table ? !section.open && { borderBottomWidth: 1, borderBottomColor: color.line } : section.roleId !== sections[0]?.roleId && { borderTopWidth: 1, borderTopColor: color.line }}>
              <Section title={section.title} open={section.open} onToggle={q.trim() ? undefined : () => fold(section.roleId)} />
            </View>
          )}
          renderItem={({ item }) => {
            const open = () => router.push(manager ? `/clubs/${clubId}/manage/member/${item.userId}` : `/clubs/${clubId}/member/${item.userId}`);
            const why = selecting ? blocked(item) : undefined;
            const on = selecting && !why && picked.has(item.userId);
            const sub = [memberRole(item), cohortText(item.cohort), genresText(item)].filter(Boolean).join(', ');
            if (table) {
              return (
                <Pressable
                  accessibilityRole={selecting ? 'checkbox' : 'button'}
                  accessibilityState={selecting ? { checked: on, disabled: !!why } : undefined}
                  accessibilityLabel={[memberName(item), memberRole(item), why].filter(Boolean).join(', ')}
                  disabled={!!why}
                  onPress={selecting ? () => toggle(item.userId) : open}
                  style={({ pressed }) => [{ flexDirection: 'row', alignItems: 'center', gap: space.md, minHeight: 56, paddingVertical: space.sm, borderBottomWidth: 1, borderBottomColor: color.line, opacity: why ? 0.4 : 1 }, pressed && { opacity: 0.7 }]}
                >
                  <View style={{ flex: 1.2, minWidth: 0, flexDirection: 'row', alignItems: 'center', gap: space.md }}>
                    <Avatar uri={item.profilePhotoThumbUrl} name={item.nickname} size={40} />
                    <Text style={[type.bodyStrong, { flex: 1, minWidth: 0 }]} numberOfLines={1}>{memberName(item)}</Text>
                  </View>
                  <Text style={[type.caption, { flex: 1, minWidth: 0, color: color.sub }]} numberOfLines={1}>{memberRole(item)}</Text>
                  <Text style={[type.caption, { width: 64, color: color.sub }]} numberOfLines={1}>{cohortText(item.cohort) ?? ''}</Text>
                  <Text style={[type.caption, { flex: 1, minWidth: 0, color: color.sub }]} numberOfLines={1}>{genresText(item)}</Text>
                  <Text style={[type.captionStrong, { width: 88, textAlign: 'right', color: on ? color.text : color.subStrong }]}>{!selecting ? '상세 보기' : why ? '바꿀 수 없음' : on ? '선택됨' : '선택'}</Text>
                </Pressable>
              );
            }
            return (
              <Row
                plain
                subLines={2}
                left={<Avatar uri={item.profilePhotoThumbUrl} name={item.nickname} size={44} />}
                title={memberName(item)}
                sub={why && !item.owner ? `${memberRole(item)}, ${why}` : sub}
                checked={selecting && !why ? on : undefined}
                disabled={!!why}
                onPress={selecting ? () => toggle(item.userId) : open}
              />
            );
          }}
          ListHeaderComponent={
            <View>
              {applicants && !q && !selecting ? <MenuRow last icon="alert" title="가입 신청" badge={`${PENDING_LABEL} ${applicants}건`} tone="strong" onPress={() => router.push(`/clubs/${clubId}/manage/applications`)} /> : null}
              {table ? (
                <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.md, minHeight: 40, borderBottomWidth: 1, borderBottomColor: color.lineStrong }}>
                  <Text style={[type.captionStrong, { flex: 1.2, minWidth: 0, color: color.sub }]}>닉네임</Text>
                  <Text style={[type.captionStrong, { flex: 1, minWidth: 0, color: color.sub }]}>역할</Text>
                  <Text style={[type.captionStrong, { width: 64, color: color.sub }]}>기수</Text>
                  <Text style={[type.captionStrong, { flex: 1, minWidth: 0, color: color.sub }]}>주 장르</Text>
                  <Text style={[type.captionStrong, { width: 88, textAlign: 'right', color: color.sub }]}>{selecting ? '선택' : '상세'}</Text>
                </View>
              ) : null}
            </View>
          }
          ListEmptyComponent={
            <Finished icon="club" title="찾는 부원이 없어요" action={<Button variant="secondary" label={RESET_SEARCH} onPress={() => setQ('')} />}>
              닉네임, 역할, 기수, 장르를 다시 확인해 보세요.
            </Finished>
          }
          ListFooterComponent={manager && knowsPast && !selecting ? <MenuRow last icon="club" title="지난 부원" onPress={() => router.push(`/clubs/${clubId}/manage/past`)} /> : undefined}
          contentContainerStyle={{ paddingBottom: space.xxl }}
          stickySectionHeadersEnabled={false}
          keyboardShouldPersistTaps="handled"
          refreshControl={<Pull onRefresh={() => members.refetch()} />}
        />
      )}
      {choosing ? (
        <Sheet pinned title={`${chosen.length}명에게 줄 역할`} onClose={() => setChoosing(false)}>
          <ScrollView style={{ flexGrow: 0, flexShrink: 1 }} contentContainerStyle={{ gap: space.sm }}>
            {(roles.data?.items ?? []).map((r) => {
              const off = !owner && !covers(perms, r.permissions);
              return (
                <RadioCard
                  key={r.roleId}
                  outline
                  title={r.name}
                  sub={[r.permissions.map((p) => PERMISSIONS[p]).join(', ') || '보기만', off ? '내게 없는 권한이 있어 줄 수 없어요' : ''].filter(Boolean).join('\n')}
                  on={chosen.every((m) => m.role.roleId === r.roleId)}
                  disabled={off}
                  onPress={() => void change(r)}
                />
              );
            })}
          </ScrollView>
        </Sheet>
      ) : null}
    </Screen>
  );
}
