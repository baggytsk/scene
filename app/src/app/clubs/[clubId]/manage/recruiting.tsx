import { useState } from 'react';
import { View } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { profileOf, useUpdateClubProfile, type ClubPreview } from '../../../../club/api';
import { ManageScreen, useManaged } from '../../../../club/manage';
import { RadioCard } from '../../../../ui/blocks';
import { Button, goBackOr, notify } from '../../../../ui/kit';
import { space } from '../../../../ui/tokens';

/** S-42F 모집 상태 */
export default function Recruiting() {
  const { club } = useManaged();
  if (!club.data) return <ManageScreen title="모집 상태" club={club} need="CLUB_MANAGE">{null}</ManageScreen>;
  return <Editor club={club} data={club.data} />;
}

function Editor({ club, data }: { club: ReturnType<typeof useManaged>['club']; data: ClubPreview }) {
  // 고르기 전에는 서버 값을 따라간다 (동아리 정보 화면의 스위치와 같은 값)
  const [picked, setPicked] = useState<boolean>();
  const on = picked ?? data.recruiting;
  const save = useUpdateClubProfile(data.clubId);
  const [busy, setBusy] = useState(false);
  const submit = async () => {
    setBusy(true);
    try {
      // 정보는 통째로 저장된다: 그사이 다른 운영진이 고친 것을 덮지 않게 방금 읽은 값에 모집만 바꿔 보낸다
      const { data: now = data } = await club.refetch({ throwOnError: true });
      await save.mutateAsync({ ...profileOf(now), recruiting: on });
      goBackOr(`/clubs/${data.clubId}/manage`);
    } catch (e) {
      notify('저장하지 못했어요', messageOf(e));
    } finally {
      setBusy(false);
    }
  };
  return (
    <ManageScreen form title="모집 상태" club={club} need="CLUB_MANAGE" footer={<Button label="저장하기" onPress={submit} busy={busy} disabled={on === data.recruiting} />}>
      <View style={{ gap: space.sm }}>
        <RadioCard outline title="모집 중" sub="동아리 찾기에서 가입 신청을 받아요" on={on} onPress={() => setPicked(true)} />
        <RadioCard outline title="모집하지 않아요" sub="가입 신청을 받지 않아요" on={!on} onPress={() => setPicked(false)} />
      </View>
    </ManageScreen>
  );
}
