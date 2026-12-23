import { useMemo, useState } from 'react';
import { FlatList, View } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { useMe } from '../../../../auth/session';
import { covers, useAssignRoles, useKick, useMembers, useRoles, type Member } from '../../../../club/api';
import { ManageScreen, useManaged } from '../../../../club/manage';
import { Avatar, Button, Check, Chip, Empty, ErrorText, SearchField, Sub, Text, confirm, notify } from '../../../../ui/kit';
import { color, space } from '../../../../ui/tokens';

/**
 * 부원 관리: 여러 명 골라 역할 지정 · 한 명 강퇴.
 * 서버는 한 명이라도 규칙에 걸리면 전부 실패하므로, 바꿀 수 없는 부원 · 역할은 고르기 전에 흐린다
 */
export default function ManageMembers() {
  const { clubId, club, perms, owner } = useManaged();
  const me = useMe();
  const members = useMembers(clubId);
  const roles = useRoles(clubId);
  const assign = useAssignRoles(clubId);
  const kick = useKick(clubId);
  const [q, setQ] = useState('');
  const [picked, setPicked] = useState<Set<string>>(new Set());
  const [roleId, setRoleId] = useState<string>();
  const [error, setError] = useState<string>();

  const rolePerms = useMemo(
    () => new Map((roles.data?.items ?? []).map((r) => [r.roleId, r.permissions])),
    [roles.data],
  );

  /** 고를 수 없는 이유. 없으면 고를 수 있음 */
  const blocked = (m: Member): string | undefined => {
    if (m.userId === me.data?.publicId) return '나';
    if (m.owner) return '소유자';
    if (!owner && !covers(perms, rolePerms.get(m.role.roleId))) return '내게 없는 권한을 가진 역할';
    return undefined;
  };

  const word = q.trim().toLowerCase();
  const list = (members.data?.items ?? []).filter(
    (m) => !word || m.nickname.toLowerCase().includes(word) || m.realName?.toLowerCase().includes(word),
  );
  const chosen = (members.data?.items ?? []).filter((m) => picked.has(m.userId));

  const toggle = (userId: string) =>
    setPicked((s) => {
      const next = new Set(s);
      if (next.has(userId)) next.delete(userId);
      else next.add(userId);
      return next;
    });

  const doAssign = async () => {
    setError(undefined);
    try {
      const res = await assign.mutateAsync({ roleId: roleId!, userIds: [...picked] });
      notify(res.changed ? `${res.changed}명의 역할을 바꿨어요` : '바뀐 부원이 없어요');
      setPicked(new Set());
    } catch (e) {
      setError(messageOf(e));
    }
  };

  const doKick = async () => {
    const target = chosen[0];
    if (!(await confirm('강퇴할까요?', `${target.nickname}님을 동아리에서 내보냅니다. 다시 신청하면 '이전에 강퇴됨'이 보여요.`, '강퇴'))) return;
    setError(undefined);
    try {
      await kick.mutateAsync(target.userId);
      setPicked(new Set());
    } catch (e) {
      setError(messageOf(e));
    }
  };

  return (
    <ManageScreen title="부원 관리" club={club} need="MEMBER_MANAGE">
      <SearchField
        value={q}
        onChangeText={setQ}
        placeholder="닉네임 · 실명 검색"
        accessibilityLabel="부원 검색"
      />
      <ErrorText>{error ?? (members.error ? messageOf(members.error) : undefined)}</ErrorText>
      <FlatList
        data={list}
        keyExtractor={(m) => m.userId}
        renderItem={({ item }) => {
          const why = blocked(item);
          const photo = <Avatar uri={item.profilePhotoThumbUrl} name={item.nickname} />;
          const name = item.realName ? `${item.nickname} (${item.realName})` : item.nickname;
          return why ? (
            <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.md, paddingVertical: 10, opacity: 0.4 }}>
              {photo}
              <View style={{ flex: 1 }}>
                <Text>{name}</Text>
                <Sub>{item.owner ? why : `${item.role.name} · ${why}`}</Sub>
              </View>
            </View>
          ) : (
            <Check left={photo} label={name} checked={picked.has(item.userId)} onToggle={() => toggle(item.userId)} right={<Sub>{item.role.name}</Sub>} />
          );
        }}
        ListEmptyComponent={members.isPending ? <Empty>불러오는 중…</Empty> : <Empty>찾는 부원이 없어요</Empty>}
        keyboardShouldPersistTaps="handled"
      />
      <View style={{ gap: 8, paddingVertical: 8, borderTopWidth: 1, borderColor: color.line }}>
        <Sub>{picked.size}명 고름 · 바꿀 역할</Sub>
        <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: 6 }}>
          {(roles.data?.items ?? []).map((r) => (
            <Chip
              key={r.roleId}
              label={r.name}
              on={roleId === r.roleId}
              disabled={!owner && !covers(perms, r.permissions)}
              onPress={() => setRoleId(r.roleId)}
            />
          ))}
        </View>
        <Button label="역할 지정" onPress={doAssign} busy={assign.isPending} disabled={!picked.size || !roleId} />
        {picked.size === 1 ? <Button variant="plain" label={`${chosen[0]?.nickname ?? ''} 강퇴`} onPress={doKick} busy={kick.isPending} /> : null}
      </View>
    </ManageScreen>
  );
}
