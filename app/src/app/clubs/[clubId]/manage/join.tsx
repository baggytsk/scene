import { router } from 'expo-router';
import { useEffect, useState } from 'react';
import { ScrollView, View } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { useJoinSettings, useRoles } from '../../../../club/api';
import { ManageScreen, useManaged } from '../../../../club/manage';
import { Button, ErrorText, PickRow, Text } from '../../../../ui/kit';
import { color, space, type } from '../../../../ui/tokens';

type Policy = 'APPROVAL' | 'AUTO';

const POLICIES = [
  { value: 'APPROVAL', label: '승인 필요' },
  { value: 'AUTO', label: '바로 가입' },
] as const;

/** 가입 설정. 관리 권한(부원 · 역할 관리 · 동아리 정보)이 든 역할은 가입 기본 역할로 고를 수 없다 */
export default function JoinSettings() {
  const { clubId, club } = useManaged();
  const roles = useRoles(clubId);
  const save = useJoinSettings(clubId);
  const [policy, setPolicy] = useState<Policy>('APPROVAL');
  const [roleId, setRoleId] = useState<string>();
  const [error, setError] = useState<string>();

  useEffect(() => {
    if (club.data) setPolicy(club.data.joinPolicy);
  }, [club.data]);
  useEffect(() => {
    const current = roles.data?.items?.find((r) => r.defaultJoin);
    if (current) setRoleId(current.roleId);
  }, [roles.data]);

  const choices = (roles.data?.items ?? []).filter((r) => !r.permissions.includes('MEMBER_MANAGE') && !r.permissions.includes('CLUB_MANAGE'));

  const submit = async () => {
    setError(undefined);
    try {
      await save.mutateAsync({ joinPolicy: policy, defaultJoinRoleId: roleId! });
      router.back();
    } catch (e) {
      setError(messageOf(e));
    }
  };

  return (
    <ManageScreen title="가입 방식" club={club} need="MEMBER_MANAGE" footer={<Button label="저장하기" onPress={submit} busy={save.isPending} disabled={!roleId} />}>
      <ScrollView contentContainerStyle={{ gap: space.lg, paddingBottom: space.lg }}>
        <View>
          <PickRow label="가입 방법" options={POLICIES} selected={[policy]} onPick={setPolicy} />
          <PickRow label="가입 기본 역할" options={choices.map((r) => ({ value: r.roleId, label: r.name }))} selected={roleId ? [roleId] : []} onPick={setRoleId} />
        </View>
        <Text style={[type.rowSub, { color: color.sub }]}>
          {policy === 'AUTO' ? '신청하면 바로 부원이 돼요.' : '관리자가 승인해야 부원이 돼요. 신청은 30일 동안 기다려요.'} 관리 권한이 있는 역할은 기본 역할로 고를 수 없어요.
        </Text>
        <ErrorText>{error ?? (roles.error ? messageOf(roles.error) : undefined)}</ErrorText>
      </ScrollView>
    </ManageScreen>
  );
}
