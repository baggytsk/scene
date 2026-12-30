import { router } from 'expo-router';
import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { covers, useJoinSettings, useRoles, type RoleItem } from '../../../../club/api';
import { PERMISSIONS } from '../../../../club/codes';
import { memberOnly, roleName } from '../../../../club/members';
import { ManageScreen, useManaged } from '../../../../club/manage';
import { RadioCard } from '../../../../ui/blocks';
import { Button, ErrorText, Note, Section } from '../../../../ui/kit';
import { space } from '../../../../ui/tokens';

type Policy = 'APPROVAL' | 'AUTO';

const POLICIES = [
  { value: 'APPROVAL', label: '승인 필요', sub: '관리자가 승인해야 부원이 돼요. 신청은 30일 동안 기다려요.' },
  { value: 'AUTO', label: '바로 가입', sub: '신청하면 바로 부원이 돼요.' },
] as const;

/** 가입 설정. 가입 기본 역할은 부원 권한(글쓰기 · 예약하기)만 있는 역할에서 고른다. 전부터 정해 둔 역할은 다시 고르지 않는 한 그대로 둔다 */
export default function JoinSettings() {
  const { clubId, club, perms, owner } = useManaged();
  const roles = useRoles(clubId, perms.has('MEMBER_MANAGE'));
  const save = useJoinSettings(clubId);
  // 고르기 전에는 서버 값을 따라간다: 다시 읽혀도 고른 것이 바뀌지 않는다
  const [pickedPolicy, setPolicy] = useState<Policy>();
  const [pickedRole, setRoleId] = useState<string>();
  const [error, setError] = useState<string>();

  const items = roles.data?.items ?? [];
  const now = items.find((r) => r.defaultJoin);
  const policy = pickedPolicy ?? club.data?.joinPolicy;
  const role = items.find((r) => r.roleId === pickedRole) ?? now;
  const legacy = now && !memberOnly(now) ? now : undefined;
  const choices = items.filter(memberOnly);
  const same = policy === club.data?.joinPolicy && role?.roleId === now?.roleId;

  const submit = async () => {
    if (!policy || !role) return;
    setError(undefined);
    try {
      await save.mutateAsync({ joinPolicy: policy, defaultJoinRoleId: role.roleId });
      router.back();
    } catch (e) {
      setError(messageOf(e));
    }
  };

  const card = (r: RoleItem, note?: string) => {
    const locked = !owner && !covers(perms, r.permissions) && r !== now;
    return (
      <RadioCard
        key={r.roleId}
        outline
        title={roleName(r)}
        sub={[r === now ? '지금 기본' : '', r.permissions.map((p) => PERMISSIONS[p]).join(', ') || '보기만', note ?? (locked ? '내게 없는 권한이 있어 고를 수 없어요' : '')].filter(Boolean).join('\n')}
        on={role?.roleId === r.roleId}
        disabled={locked}
        onPress={() => setRoleId(r.roleId)}
      />
    );
  };

  return (
    <ManageScreen form title="가입 방식" club={club} need="MEMBER_MANAGE" footer={<Button label="저장하기" onPress={submit} busy={save.isPending} disabled={!policy || !role || same} />}>
      <ScrollView contentContainerStyle={{ gap: space.lg, paddingBottom: space.lg }}>
        <View style={{ gap: space.sm }}>
          {POLICIES.map((p) => (
            <RadioCard key={p.value} outline title={p.label} sub={p.sub} on={policy === p.value} onPress={() => setPolicy(p.value)} />
          ))}
        </View>
        <View style={{ gap: space.sm }}>
          <Section title="가입하면 받는 역할" />
          {legacy ? card(legacy, '운영 권한이 있어요. 새로 가입한 모두가 이 권한을 받으니 다른 역할로 바꾸는 것이 좋아요') : null}
          {choices.map((r) => card(r))}
          <Note>글쓰기와 예약하기만 있는 역할을 고를 수 있어요.</Note>
        </View>
        <ErrorText>{error ?? (roles.error ? messageOf(roles.error) : undefined)}</ErrorText>
        {roles.error ? <Button variant="secondary" label="다시 시도" onPress={() => void roles.refetch()} busy={roles.isRefetching} /> : null}
      </ScrollView>
    </ManageScreen>
  );
}
