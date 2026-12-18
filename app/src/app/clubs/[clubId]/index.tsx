import { router, useLocalSearchParams } from 'expo-router';
import { Image, Pressable, ScrollView, Text, View } from 'react-native';
import { messageOf } from '../../../api/errors';
import { loginThenReturn } from '../../../auth/returnTo';
import { useMe } from '../../../auth/session';
import { useCancelApplication, useClub } from '../../../club/api';
import { CLUB_TYPES, GENRES, REGIONS } from '../../../club/codes';
import { shareLink } from '../../../share/shareLink';
import { Button, ErrorText, Header, Loading, Screen, Sub, Title, colors, confirm } from '../../../ui/kit';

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
  const place = [c.school?.name ?? CLUB_TYPES[c.type], REGIONS[c.region]].join(' · ');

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
    <Screen>
      <Header
        title={c.name}
        right={
          c.shareUrl ? (
            <Pressable accessibilityRole="button" hitSlop={12} onPress={() => shareLink(c.name, c.shareUrl!)}>
              <Text style={{ fontSize: 15, fontWeight: '600', color: colors.text }}>공유</Text>
            </Pressable>
          ) : undefined
        }
      />
      <ScrollView contentContainerStyle={{ gap: 12 }}>
        {c.coverPhoto ? (
          <Image source={{ uri: c.coverPhoto.url }} style={{ width: '100%', aspectRatio: 16 / 9, borderRadius: 10 }} />
        ) : null}
        <Title>{c.name}</Title>
        <Sub>
          {place} · 부원 {c.memberCount}명 · {c.recruiting ? '모집 중' : '모집 마감'}
        </Sub>
        {c.genres.length ? <Sub>{c.genres.map((g) => GENRES[g]).join(' · ')}</Sub> : null}
        {c.intro ? <Text style={{ fontSize: 15, lineHeight: 22, color: colors.text }}>{c.intro}</Text> : null}
      </ScrollView>
      <ErrorText>{cancel.error ? messageOf(cancel.error) : undefined}</ErrorText>
      {my?.status === 'ACTIVE' ? (
        <Button label="내 동아리로" onPress={() => router.dismissTo(`/club?clubId=${clubId}`)} />
      ) : my?.status === 'PENDING' ? (
        <View style={{ gap: 8 }}>
          <Sub>승인 대기 중이에요 · 30일 안에 처리되지 않으면 자동으로 취소돼요</Sub>
          <Button variant="plain" label="신청 취소" onPress={cancelApplication} busy={cancel.isPending} />
        </View>
      ) : c.recruiting ? (
        <Button label="가입 신청" onPress={apply} />
      ) : (
        <Button label="모집 마감" onPress={() => undefined} disabled />
      )}
    </Screen>
  );
}
