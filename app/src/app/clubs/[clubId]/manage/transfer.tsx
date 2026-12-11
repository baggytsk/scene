import { router } from 'expo-router';
import { useEffect, useState } from 'react';
import { ScrollView, View } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { useMembers, useRoles, useTransferOwner } from '../../../../club/api';
import { ManageScreen, useManaged } from '../../../../club/manage';
import { Button, Chip, Empty, ErrorText, Row, Sub, colors, confirm } from '../../../../ui/kit';

/** 소유자 넘기기: 받는 사람(활동 부원) · 넘긴 뒤 내 역할(기본 '운영진') */
export default function Transfer() {
  const { clubId, club } = useManaged();
  const members = useMembers(clubId);
  const roles = useRoles(clubId);
  const transfer = useTransferOwner(clubId);
  const [to, setTo] = useState<string>();
  const [myRole, setMyRole] = useState<string>();
  const [error, setError] = useState<string>();

  const candidates = (members.data?.items ?? []).filter((m) => !m.owner);
  const target = candidates.find((m) => m.userId === to);

  useEffect(() => {
    const items = roles.data?.items ?? [];
    const staff = items.find((r) => r.name === '운영진') ?? items.find((r) => r.permissions.includes('MEMBER_MANAGE'));
    if (staff && !myRole) setMyRole(staff.roleId);
  }, [roles.data, myRole]);

  const submit = async () => {
    if (!target) return;
    const roleName = roles.data?.items?.find((r) => r.roleId === myRole)?.name ?? '';
    if (!(await confirm('소유자를 넘길까요?', `${target.nickname}님이 소유자가 되고, 나는 '${roleName}' 역할이 돼요. 되돌리려면 새 소유자가 다시 넘겨야 해요.`, '넘기기'))) return;
    setError(undefined);
    try {
      await transfer.mutateAsync({ userId: target.userId, previousOwnerRoleId: myRole });
      router.dismissTo(`/club?clubId=${clubId}`);
    } catch (e) {
      setError(messageOf(e));
    }
  };

  return (
    <ManageScreen title="소유자 넘기기" club={club} need="owner">
      <ScrollView contentContainerStyle={{ gap: 12, paddingBottom: 24 }}>
        <Sub>받는 사람</Sub>
        <View style={{ borderWidth: 1, borderColor: colors.line, borderRadius: 8, paddingHorizontal: 12 }}>
          {candidates.map((m) => (
            <Row
              key={m.userId}
              title={m.realName ? `${m.nickname} (${m.realName})` : m.nickname}
              sub={m.role.name}
              right={m.userId === to ? <Sub>✓</Sub> : <Sub> </Sub>}
              onPress={() => setTo(m.userId)}
            />
          ))}
          {!candidates.length ? <Empty>{members.isPending ? '불러오는 중…' : '넘길 부원이 없어요'}</Empty> : null}
        </View>
        <Sub>넘긴 뒤 내 역할</Sub>
        <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: 6 }}>
          {(roles.data?.items ?? []).map((r) => (
            <Chip key={r.roleId} label={r.name} on={myRole === r.roleId} onPress={() => setMyRole(r.roleId)} />
          ))}
        </View>
        <ErrorText>{error}</ErrorText>
        <Button label="넘기기" onPress={submit} busy={transfer.isPending} disabled={!target || !myRole} />
      </ScrollView>
    </ManageScreen>
  );
}
