import { router } from 'expo-router';
import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { useDeleteClub } from '../../../../club/api';
import { ManageScreen, useManaged } from '../../../../club/manage';
import { Button, ErrorText, Field, Sub, Title } from '../../../../ui/kit';
import { space } from '../../../../ui/tokens';

/** 동아리 삭제: 이름을 똑같이 쳐야 버튼이 켜진다. 끝나면 관리 화면들을 닫고 내 동아리로 */
export default function DeleteClub() {
  const { clubId, club } = useManaged();
  const remove = useDeleteClub(clubId);
  const [typed, setTyped] = useState('');
  const [error, setError] = useState<string>();
  const name = club.data?.name ?? '';

  const submit = async () => {
    setError(undefined);
    try {
      await remove.mutateAsync();
      router.dismissTo('/club');
    } catch (e) {
      setError(messageOf(e));
    }
  };

  return (
    <ManageScreen title="동아리 삭제" club={club} need="owner" footer={<Button variant="danger" label="삭제하기" onPress={submit} busy={remove.isPending} disabled={!name || typed.trim() !== name} />}>
      <ScrollView contentContainerStyle={{ gap: space.lg }} keyboardShouldPersistTaps="handled">
        <View style={{ gap: space.sm }}>
          <Title>동아리를 삭제할까요?</Title>
          <Sub>모든 부원이 동아리에서 빠지고, 예약과 기다리던 가입 신청도 사라져요. 되돌릴 수 없어요.</Sub>
        </View>
        <Field label={`확인을 위해 '${name}'을(를) 그대로 쳐 주세요`} value={typed} onChangeText={setTyped} autoCapitalize="none" />
        <ErrorText>{error}</ErrorText>
      </ScrollView>
    </ManageScreen>
  );
}
