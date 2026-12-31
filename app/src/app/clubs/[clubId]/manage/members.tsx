import { useState } from 'react';
import { FlatList, Pressable, ScrollView, View, useWindowDimensions } from 'react-native';
import { isWeb } from '../../../../auth/tokens';
import { messageOf } from '../../../../api/errors';
import { useMe } from '../../../../auth/session';
import { covers, useAssignRoles, useMembers, useRoles, type Member } from '../../../../club/api';
import { PERMISSIONS } from '../../../../club/codes';
import { lockedReason, memberName, memberRole, operating, roleName } from '../../../../club/members';
import { ManageScreen, useManaged } from '../../../../club/manage';
import { ListLoading, RadioCard } from '../../../../ui/blocks';
import { Avatar, Button, Check, Empty, ErrorState, ErrorText, HeaderNote, InfoRow, SearchField, Sheet, Sub, Text, confirm, notify, useStacked } from '../../../../ui/kit';
import { color, space, type } from '../../../../ui/tokens';

/**
 * 부원 관리: 여러 명 골라 역할 지정 (한 명씩은 부원 상세에서).
 * 서버는 한 명이라도 규칙에 걸리면 전부 실패하므로, 바꿀 수 없는 부원 · 역할은 고르기 전에 흐린다
 */
export default function ManageMembers() {
  const { clubId, club, perms, owner } = useManaged();
  const me = useMe();
  const members = useMembers(clubId);
  const roles = useRoles(clubId, perms.has('MEMBER_MANAGE'));
  const assign = useAssignRoles(clubId);
  const [q, setQ] = useState('');
  const [picked, setPicked] = useState<Set<string>>(new Set());
  const [roleId, setRoleId] = useState<string>();
  const stacked = useStacked();
  const table = isWeb && useWindowDimensions().width > 1023;
  const [picking, setPicking] = useState(false);
  const [error, setError] = useState<string>();

  const blocked = (m: Member) => lockedReason(m, { userId: me.data?.publicId, owner, perms }, roles.data?.items);

  // 고른 뒤 나갔거나 바꿀 수 없게 된 부원은 뺀다 (한 명이라도 걸리면 서버가 모두 거절한다)
  const chosen = (members.data?.items ?? []).filter((m) => picked.has(m.userId) && !blocked(m));
  const items = roles.data?.items ?? [];
  const target = items.find((r) => r.roleId === roleId);

  const word = q.trim().toLowerCase();
  const list = (members.data?.items ?? []).filter(
    (m) => !word || m.nickname.toLowerCase().includes(word) || m.realName?.toLowerCase().includes(word),
  );

  const toggle = (userId: string) =>
    setPicked((s) => {
      const next = new Set(s);
      if (next.has(userId)) next.delete(userId);
      else next.add(userId);
      return next;
    });

  const doAssign = async () => {
    setError(undefined);
    if (!target) return;
    const managers = chosen.filter((m) => m.role.manager).length;
    const warnings = [
      operating(target.permissions) && `${chosen.length}명이 ${target.permissions.map((p) => PERMISSIONS[p]).join(', ')} 권한을 받아요.`,
      managers > 0 && `매니저 ${managers}명은 매니저 이름과 권한이 사라져요.`,
    ].filter(Boolean);
    if (warnings.length && !(await confirm(`${chosen.length}명의 역할을 바꿀까요?`, warnings.join(' '), '바꾸기'))) return;
    try {
      const res = await assign.mutateAsync({ roleId: target.roleId, userIds: chosen.map((m) => m.userId) });
      notify(res.changed ? `${res.changed}명의 역할을 바꿨어요` : '바뀐 부원이 없어요');
      setPicked(new Set());
    } catch (e) {
      setError(messageOf(e));
    }
  };

  // 글자를 많이 키우면 역할과 검색이 목록을 밀어내서, 목록과 함께 움직이게 한다
  const top = (
    <View style={{ gap: space.md }}>
      {roles.data ? (
        <View>
          <InfoRow label="바꿀 역할" value={target ? roleName(target) : '고르기'} onPress={() => setPicking(true)} />
        </View>
      ) : roles.error ? (
        <View style={{ gap: space.sm }}>
          <ErrorText>{`역할을 불러오지 못했어요. ${messageOf(roles.error)}`}</ErrorText>
          <Button variant="secondary" label="다시 시도" onPress={() => void roles.refetch()} busy={roles.isRefetching} />
        </View>
      ) : null}
      <SearchField
        value={q}
        onChangeText={setQ}
        placeholder="닉네임, 실명 검색"
        accessibilityLabel="부원 검색"
      />
    </View>
  );
  return (
    <ManageScreen
      title="여러 명 역할 바꾸기"
      club={club}
      need="MEMBER_MANAGE"
      footer={<Button label={chosen.length ? `${chosen.length}명 역할 바꾸기` : '역할 바꾸기'} onPress={doAssign} busy={assign.isPending} disabled={!chosen.length || !target} />}
      right={chosen.length ? <HeaderNote>{`${chosen.length}명 선택`}</HeaderNote> : undefined}
    >
      {stacked ? null : top}
      <ErrorText>{error}</ErrorText>
      <FlatList
        ListHeaderComponent={
          stacked ? (
            top
          ) : table && list.length ? (
            <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.md, minHeight: 40, borderBottomWidth: 1, borderBottomColor: color.lineStrong }}>
              <Text style={[type.captionStrong, { flex: 1.2, minWidth: 0, color: color.sub }]}>닉네임</Text>
              <Text style={[type.captionStrong, { flex: 1, minWidth: 0, color: color.sub }]}>현재 역할</Text>
              <Text style={[type.captionStrong, { width: 72, textAlign: 'right', color: color.sub }]}>선택</Text>
            </View>
          ) : undefined
        }
        data={list}
        keyExtractor={(m) => m.userId}
        renderItem={({ item }) => {
          const why = blocked(item);
          const photo = <Avatar uri={item.profilePhotoThumbUrl} name={item.nickname} />;
          const name = memberName(item);
          if (table) {
            const on = picked.has(item.userId);
            return (
              <Pressable
                accessibilityRole="checkbox"
                accessibilityState={{ checked: on, disabled: !!why }}
                accessibilityLabel={why ? `${name}, ${why}` : name}
                disabled={!!why}
                onPress={() => toggle(item.userId)}
                style={({ pressed }) => [{ flexDirection: 'row', alignItems: 'center', gap: space.md, minHeight: 56, paddingVertical: space.sm, borderBottomWidth: 1, borderBottomColor: color.line, opacity: why ? 0.4 : 1 }, pressed && { opacity: 0.7 }]}
              >
                <View style={{ flex: 1.2, minWidth: 0, flexDirection: 'row', alignItems: 'center', gap: space.md }}>
                  {photo}
                  <Text style={[type.bodyStrong, { flex: 1, minWidth: 0 }]} numberOfLines={1}>{name}</Text>
                </View>
                <Text style={[type.caption, { flex: 1, minWidth: 0, color: color.sub }]} numberOfLines={2}>{why ? (item.owner ? why : `${memberRole(item)}, ${why}`) : memberRole(item)}</Text>
                <Text style={[type.captionStrong, { width: 72, textAlign: 'right', color: on ? color.text : color.sub }]}>{why ? '바꿀 수 없어요' : on ? '선택됨' : '고르기'}</Text>
              </Pressable>
            );
          }
          return why ? (
            <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.md, paddingVertical: 10, opacity: 0.4 }}>
              {photo}
              <View style={{ flex: 1 }}>
                <Text>{name}</Text>
                <Sub>{item.owner ? why : `${memberRole(item)}, ${why}`}</Sub>
              </View>
            </View>
          ) : (
            <Check left={photo} label={name} sub={memberRole(item)} checked={picked.has(item.userId)} onToggle={() => toggle(item.userId)} />
          );
        }}
        ListEmptyComponent={members.isPending ? <ListLoading what="부원을" left="round" /> : members.error ? <ErrorState message={messageOf(members.error)} onRetry={() => void members.refetch()} /> : <Empty title="찾는 부원이 없어요" />}
        keyboardShouldPersistTaps="handled"
      />
      {picking ? (
        <Sheet pinned title="바꿀 역할" message="역할은 한 사람에게 하나만 줄 수 있어요." onClose={() => setPicking(false)}>
          <ScrollView style={{ flexGrow: 0, flexShrink: 1 }} contentContainerStyle={{ gap: space.sm }}>
            {items.map((r) => {
              const off = !owner && !covers(perms, r.permissions);
              return (
                <RadioCard
                  key={r.roleId}
                  outline
                  title={roleName(r)}
                  sub={[r.permissions.map((p) => PERMISSIONS[p]).join(', ') || '보기만', off ? '내게 없는 권한이 있어 줄 수 없어요' : ''].filter(Boolean).join('\n')}
                  on={r.roleId === roleId}
                  disabled={off}
                  onPress={() => {
                    setRoleId(r.roleId);
                    setPicking(false);
                  }}
                />
              );
            })}
          </ScrollView>
        </Sheet>
      ) : null}
    </ManageScreen>
  );
}
