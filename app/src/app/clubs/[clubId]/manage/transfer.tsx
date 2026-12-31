import { router } from 'expo-router';
import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { useMembers, useRoles, useTransferOwner } from '../../../../club/api';
import { ManageScreen, useManaged } from '../../../../club/manage';
import { memberName, memberRole, roleName } from '../../../../club/members';
import { ListLoading, RadioCard } from '../../../../ui/blocks';
import { Button, Empty, ErrorState, ErrorText, Note, PickRow, SearchField, Sub, Title, confirm } from '../../../../ui/kit';
import { space } from '../../../../ui/tokens';

/** 소유자 넘기기: 받는 사람(활동 부원) · 넘긴 뒤 내 역할(기본 '운영진') */
export default function Transfer() {
  const { clubId, club, owner } = useManaged();
  const members = useMembers(clubId);
  const roles = useRoles(clubId, owner);
  const transfer = useTransferOwner(clubId);
  const [to, setTo] = useState<string>();
  const [picked, setMyRole] = useState<string>();
  const [q, setQ] = useState('');
  const [error, setError] = useState<string>();

  const candidates = (members.data?.items ?? []).filter((m) => !m.owner);
  const target = candidates.find((m) => m.userId === to);

  const word = q.trim().toLowerCase();
  // 고른 사람은 검색에 걸리지 않아도 보인다
  const list = candidates.filter((m) => !word || m.userId === to || [m.nickname, m.realName, memberRole(m)].some((v) => v?.toLowerCase().includes(word)));
  const items = roles.data?.items ?? [];
  const myRole = picked ?? (items.find((r) => r.staff) ?? items.find((r) => r.permissions.includes('MEMBER_MANAGE')))?.roleId;

  const submit = async () => {
    if (!target) return;
    const mine = items.find((r) => r.roleId === myRole);
    if (!(await confirm('소유자를 이전할까요?', `${target.nickname}님이 소유자가 되고, 지금 역할(${memberRole(target)})은 끝나요. 나는 '${mine ? roleName(mine) : ''}' 역할이 돼요. 되돌리려면 새 소유자가 다시 이전해야 해요.`, '이전하기'))) return;
    setError(undefined);
    try {
      await transfer.mutateAsync({ userId: target.userId, previousOwnerRoleId: myRole });
      router.dismissTo(`/club?clubId=${clubId}`);
    } catch (e) {
      setError(messageOf(e));
    }
  };

  return (
    <ManageScreen form title="소유자 이전" club={club} need="owner" footer={<Button label="소유자 이전하기" onPress={submit} busy={transfer.isPending} disabled={!target || !myRole} />}>
      <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}>
        <View style={{ gap: space.sm }}>
          <Title>새 소유자 선택</Title>
          <Sub>동아리 삭제와 소유자 이전 권한이 함께 넘어가요.</Sub>
        </View>
        <View style={{ gap: space.sm }}>
          {candidates.length ? <SearchField value={q} onChangeText={setQ} placeholder="닉네임, 실명, 역할 검색" accessibilityLabel="새 소유자 검색" /> : null}
          {list.map((m) => (
            <RadioCard outline key={m.userId} title={memberName(m)} sub={memberRole(m)} on={m.userId === to} onPress={() => setTo(m.userId)} />
          ))}
          {members.isPending ? (
            <ListLoading what="부원을" />
          ) : !members.data ? (
            <ErrorState message={messageOf(members.error)} onRetry={() => void members.refetch()} />
          ) : !candidates.length ? (
            <Empty title="넘길 부원이 없어요">부원이 들어오면 넘길 수 있어요.</Empty>
          ) : !list.length ? (
            <Empty title="찾는 부원이 없어요" />
          ) : null}
        </View>
        {roles.error ? <Button variant="secondary" label="역할 다시 불러오기" onPress={() => void roles.refetch()} busy={roles.isRefetching} /> : null}
        <PickRow label="이전한 뒤 내 역할" options={items.map((r) => ({ value: r.roleId, label: roleName(r) }))} selected={myRole ? [myRole] : []} onPick={setMyRole} />
        <Note>되돌리려면 새 소유자가 다시 이전해야 해요.</Note>
        <ErrorText>{error ?? (roles.error ? messageOf(roles.error) : undefined)}</ErrorText>
      </ScrollView>
    </ManageScreen>
  );
}
