import { router } from 'expo-router';
import { useEffect, useState } from 'react';
import { ScrollView, View } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { useMembers, useRoles, useTransferOwner } from '../../../../club/api';
import { ManageScreen, useManaged } from '../../../../club/manage';
import { memberName, memberRole, roleName } from '../../../../club/members';
import { RadioCard } from '../../../../ui/blocks';
import { Button, Empty, ErrorText, Note, PickRow, Sub, Title, confirm } from '../../../../ui/kit';
import { space } from '../../../../ui/tokens';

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
    const staff = items.find((r) => r.staff) ?? items.find((r) => r.permissions.includes('MEMBER_MANAGE'));
    if (staff && !myRole) setMyRole(staff.roleId);
  }, [roles.data, myRole]);

  const submit = async () => {
    if (!target) return;
    const mine = roles.data?.items?.find((r) => r.roleId === myRole);
    if (!(await confirm('소유자를 이전할까요?', `${target.nickname}님이 소유자가 되고, 나는 '${mine ? roleName(mine) : ''}' 역할이 돼요.${target.role.manager ? ` ${target.nickname}님의 매니저는 끝나요.` : ''} 되돌리려면 새 소유자가 다시 이전해야 해요.`, '이전하기'))) return;
    setError(undefined);
    try {
      await transfer.mutateAsync({ userId: target.userId, previousOwnerRoleId: myRole });
      router.dismissTo(`/club?clubId=${clubId}`);
    } catch (e) {
      setError(messageOf(e));
    }
  };

  return (
    <ManageScreen title="소유자 이전" club={club} need="owner" footer={<Button label="소유자 이전하기" onPress={submit} busy={transfer.isPending} disabled={!target || !myRole} />}>
      <ScrollView contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}>
        <View style={{ gap: space.sm }}>
          <Title>새 소유자를 골라주세요</Title>
          <Sub>소유자는 동아리 삭제와 소유자 이전을 할 수 있어요.</Sub>
        </View>
        <View style={{ gap: space.sm }}>
          {candidates.map((m) => (
            <RadioCard key={m.userId} title={memberName(m)} sub={memberRole(m)} on={m.userId === to} onPress={() => setTo(m.userId)} />
          ))}
          {!candidates.length ? <Empty title={members.isPending ? '불러오는 중…' : '넘길 부원이 없어요'} /> : null}
        </View>
        <PickRow label="이전한 뒤 내 역할" options={(roles.data?.items ?? []).map((r) => ({ value: r.roleId, label: roleName(r) }))} selected={myRole ? [myRole] : []} onPick={setMyRole} />
        <Note>되돌리려면 새 소유자가 다시 이전해야 해요.</Note>
        <ErrorText>{error}</ErrorText>
      </ScrollView>
    </ManageScreen>
  );
}
