import { router, useLocalSearchParams } from 'expo-router';
import { Image, ScrollView, View } from 'react-native';
import { messageOf } from '../../../api/errors';
import { loginThenReturn } from '../../../auth/returnTo';
import { useMe } from '../../../auth/session';
import { useCancelApplication, useClub } from '../../../club/api';
import { CLUB_TYPES, GENRES, REGIONS } from '../../../club/codes';
import { shareLink } from '../../../share/shareLink';
import { Button, ErrorText, Header, IconButton, Loading, Screen, Sub, Text, Title, confirm } from '../../../ui/kit';
import { color, radius, space, type } from '../../../ui/tokens';

/** S-31 동아리 미리보기. 비로그인도 본다. 버튼은 내 가입 상태로 정한다. '공유'는 부원 초대 링크 겸용 (FN-63) */
export default function ClubPreviewScreen() {
  const { clubId } = useLocalSearchParams<{ clubId: string }>();
  const me = useMe();
  const club = useClub(clubId);
  const cancel = useCancelApplication(clubId);

  if (club.isPending) {
    return <Loading />;
  }
  if (!club.data) {
    return (
      <Screen>
        <Header title="동아리" />
        <ErrorText>{messageOf(club.error)}</ErrorText>
      </Screen>
    );
  }

  const c = club.data;
  const my = c.myMembership;
  const place = [c.school?.name ?? CLUB_TYPES[c.type], REGIONS[c.region]].join(', ');

  const apply = () => {
    const path = `/clubs/${clubId}/apply`;
    if (me.data) {
      router.push(path);
    } else {
      loginThenReturn(path);
    }
  };

  const cancelApplication = async () => {
    if (await confirm('신청을 취소할까요?', `${c.name} 가입 신청을 취소합니다.`, '신청 취소')) {
      cancel.mutate();
    }
  };

  return (
    <Screen
      footer={
        <>
          <ErrorText>{cancel.error ? messageOf(cancel.error) : undefined}</ErrorText>
          {my?.status === 'ACTIVE' ? (
            <Button label="내 동아리로" onPress={() => router.dismissTo(`/club?clubId=${clubId}`)} />
          ) : my?.status === 'PENDING' ? (
            <>
              <Text style={[type.rowSub, { color: color.sub }]}>승인을 기다리고 있어요. 30일 안에 처리되지 않으면 저절로 취소돼요.</Text>
              <Button variant="secondary" label="신청 취소" onPress={cancelApplication} busy={cancel.isPending} />
            </>
          ) : (
            <Button label={c.recruiting ? '가입 신청하기' : '모집 마감'} onPress={apply} disabled={!c.recruiting} />
          )}
        </>
      }
    >
      <Header title="동아리" right={c.shareUrl ? <IconButton icon="share" name="공유" onPress={() => shareLink(c.name, c.shareUrl!)} /> : undefined} />
      <ScrollView showsVerticalScrollIndicator={false} contentContainerStyle={{ gap: space.lg }}>
        {c.coverPhoto ? <Image source={{ uri: c.coverPhoto.url }} accessibilityLabel="대표 사진" style={{ width: '100%', height: 160, borderRadius: radius.xl }} /> : null}
        <View style={{ gap: space.xs }}>
          <Title>{c.name}</Title>
          <Sub>{[place, ...c.genres.map((g) => GENRES[g]), `부원 ${c.memberCount}명`, c.recruiting ? '모집 중' : '모집 마감'].join(', ')}</Sub>
        </View>
        {c.intro ? <Text style={[type.label, { lineHeight: 22, color: color.sub }]}>{c.intro}</Text> : null}
      </ScrollView>
    </Screen>
  );
}
