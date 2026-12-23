import { useState } from 'react';
import { View } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { useUpdateClubProfile, type ClubPreview } from '../../../../club/api';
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
  const [on, setOn] = useState(data.recruiting);
  const save = useUpdateClubProfile(data.clubId);
  const submit = async () => {
    try {
      // 정보는 통째로 저장되므로 나머지는 지금 값을 그대로 보낸다
      await save.mutateAsync({ intro: data.intro, genres: data.genres, region: data.region, coverPhotoId: data.coverPhoto?.photoId, recruiting: on });
      goBackOr(`/clubs/${data.clubId}/manage`);
    } catch (e) {
      notify('저장하지 못했어요', messageOf(e));
    }
  };
  return (
    <ManageScreen title="모집 상태" club={club} need="CLUB_MANAGE" footer={<Button label="저장하기" onPress={submit} busy={save.isPending} />}>
      <View style={{ gap: space.sm }}>
        <RadioCard title="모집 중" sub="동아리 찾기에서 가입 신청을 받아요" on={on} onPress={() => setOn(true)} />
        <RadioCard title="모집 마감" sub="가입 신청을 받지 않아요" on={!on} onPress={() => setOn(false)} />
      </View>
    </ManageScreen>
  );
}
