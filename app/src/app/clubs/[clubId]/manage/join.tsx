import { router } from 'expo-router';
import { useEffect, useState } from 'react';
import { ScrollView, View } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { useJoinSettings, useRoles } from '../../../../club/api';
import { ManageScreen, useManaged } from '../../../../club/manage';
import { Button, Chip, ErrorText, Sub } from '../../../../ui/kit';

type Policy = 'APPROVAL' | 'AUTO';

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
    <ManageScreen title="가입 설정" club={club} need="MEMBER_MANAGE">
      <ScrollView contentContainerStyle={{ gap: 12, paddingBottom: 24 }}>
        <Sub>가입 방법</Sub>
        <View style={{ flexDirection: 'row', gap: 8 }}>
          <Chip label="승인 필요" on={policy === 'APPROVAL'} onPress={() => setPolicy('APPROVAL')} />
          <Chip label="바로 가입" on={policy === 'AUTO'} onPress={() => setPolicy('AUTO')} />
        </View>
        <Sub>{policy === 'AUTO' ? '신청하면 바로 부원이 돼요' : '관리자가 승인해야 부원이 돼요. 신청은 30일 동안 기다려요'}</Sub>
        <Sub>가입 기본 역할</Sub>
        <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: 6 }}>
          {(roles.data?.items ?? []).map((r) => (
            <Chip
              key={r.roleId}
              label={r.name}
              on={roleId === r.roleId}
              disabled={r.permissions.includes('MEMBER_MANAGE') || r.permissions.includes('CLUB_MANAGE')}
              onPress={() => setRoleId(r.roleId)}
            />
          ))}
        </View>
        <Sub>관리 권한이 있는 역할은 고를 수 없어요</Sub>
        <ErrorText>{error ?? (roles.error ? messageOf(roles.error) : undefined)}</ErrorText>
        <Button label="저장" onPress={submit} busy={save.isPending} disabled={!roleId} />
      </ScrollView>
    </ManageScreen>
  );
}
