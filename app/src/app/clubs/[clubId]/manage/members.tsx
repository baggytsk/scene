import { useState } from 'react';
import { FlatList, View } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { useMe } from '../../../../auth/session';
import { covers, useAssignRoles, useMembers, useRoles, type Member } from '../../../../club/api';
import { lockedReason, memberName, memberRole, roleName } from '../../../../club/members';
import { ManageScreen, useManaged } from '../../../../club/manage';
import { ListLoading } from '../../../../ui/blocks';
import { Avatar, Button, Check, Chip, Empty, ErrorText, Label, SearchField, Sub, Text, confirm, notify } from '../../../../ui/kit';
import { color, space } from '../../../../ui/tokens';

/**
 * 부원 관리: 여러 명 골라 역할 지정 (한 명씩은 부원 상세에서).
 * 서버는 한 명이라도 규칙에 걸리면 전부 실패하므로, 바꿀 수 없는 부원 · 역할은 고르기 전에 흐린다
 */
export default function ManageMembers() {
  const { clubId, club, perms, owner } = useManaged();
  const me = useMe();
  const members = useMembers(clubId);
  const roles = useRoles(clubId);
  const assign = useAssignRoles(clubId);
  const [q, setQ] = useState('');
  const [picked, setPicked] = useState<Set<string>>(new Set());
  const [roleId, setRoleId] = useState<string>();
  const [error, setError] = useState<string>();

  const blocked = (m: Member) => lockedReason(m, { userId: me.data?.publicId, owner, perms }, roles.data?.items);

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
    const managers = (members.data?.items ?? []).filter((m) => picked.has(m.userId) && m.role.manager).length;
    if (managers && !(await confirm('역할을 바꿀까요?', `고른 부원 가운데 매니저 ${managers}명은 매니저 이름과 권한이 사라져요.`, '바꾸기', 'primary'))) return;
    try {
      const res = await assign.mutateAsync({ roleId: roleId!, userIds: [...picked] });
      notify(res.changed ? `${res.changed}명의 역할을 바꿨어요` : '바뀐 부원이 없어요');
      setPicked(new Set());
    } catch (e) {
      setError(messageOf(e));
    }
  };

  return (
    <ManageScreen title="여러 명 역할 바꾸기" club={club} need="MEMBER_MANAGE">
      <SearchField
        value={q}
        onChangeText={setQ}
        placeholder="닉네임, 실명 검색"
        accessibilityLabel="부원 검색"
      />
      <ErrorText>{error ?? (members.error ? messageOf(members.error) : undefined)}</ErrorText>
      <FlatList
        data={list}
        keyExtractor={(m) => m.userId}
        renderItem={({ item }) => {
          const why = blocked(item);
          const photo = <Avatar uri={item.profilePhotoThumbUrl} name={item.nickname} />;
          const name = memberName(item);
          return why ? (
            <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.md, paddingVertical: 10, opacity: 0.4 }}>
              {photo}
              <View style={{ flex: 1 }}>
                <Text>{name}</Text>
                <Sub>{item.owner ? why : `${memberRole(item)}, ${why}`}</Sub>
              </View>
            </View>
          ) : (
            <Check left={photo} label={name} checked={picked.has(item.userId)} onToggle={() => toggle(item.userId)} right={<Sub>{memberRole(item)}</Sub>} />
          );
        }}
        ListEmptyComponent={members.isPending ? <ListLoading what="부원을" left="round" /> : <Empty title="찾는 부원이 없어요" />}
        keyboardShouldPersistTaps="handled"
      />
      <View style={{ gap: 8, paddingVertical: 8, borderTopWidth: 1, borderColor: color.line }}>
        <Label>바꿀 역할</Label>
        <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: 6 }}>
          {(roles.data?.items ?? []).map((r) => (
            <Chip
              key={r.roleId}
              label={roleName(r)}
              on={roleId === r.roleId}
              disabled={!owner && !covers(perms, r.permissions)}
              onPress={() => setRoleId(r.roleId)}
            />
          ))}
        </View>
        <Button label={picked.size ? `${picked.size}명 역할 바꾸기` : '역할 바꾸기'} onPress={doAssign} busy={assign.isPending} disabled={!picked.size || !roleId} />
      </View>
    </ManageScreen>
  );
}
