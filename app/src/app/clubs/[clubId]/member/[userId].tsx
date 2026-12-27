import { router, useLocalSearchParams } from 'expo-router';
import { ScrollView, View } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { useMe } from '../../../../auth/session';
import { useClub, useMembers } from '../../../../club/api';
import { ClubRow } from '../../../../club/ClubRow';
import { GENRES } from '../../../../club/codes';
import { cohortText, memberRole } from '../../../../club/members';
import { useBlocks } from '../../../../report/api';
import { ReportRows } from '../../../../report/ReportMenu';
import { monthDay, seoulDate } from '../../../../reservation/seoul';
import { Finished, KeyValue } from '../../../../ui/blocks';
import { Avatar, Button, ErrorState, Header, Loading, Note, Screen, Section, Text } from '../../../../ui/kit';
import { color, space, type } from '../../../../ui/tokens';

/** 부원 프로필. 같은 동아리 부원끼리 본다. 부원 목록 응답으로 그린다 */
export default function MemberProfile() {
  const { clubId, userId } = useLocalSearchParams<{ clubId: string; userId: string }>();
  const me = useMe();
  const members = useMembers(clubId);
  const blocked = useBlocks().data?.items.some((b) => b.userId === userId);
  const club = useClub(clubId).data;
  if (members.isPending || me.isPending) return <Loading />;
  const m = members.data?.items?.find((x) => x.userId === userId);
  const mine = userId === me.data?.publicId;
  return (
    <Screen footer={m && mine ? <Button variant="secondary" label="동아리 프로필 고치기" onPress={() => router.push(`/clubs/${clubId}/me`)} /> : undefined}>
      <Header title="프로필" />
      {!members.data ? (
        <ErrorState message={messageOf(members.error)} onRetry={() => void members.refetch()} />
      ) : !m ? (
        <Finished icon="club" title="이 부원이 없어요">동아리를 나갔을 수 있어요.</Finished>
      ) : (
        <ScrollView contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}>
          <View style={{ alignItems: 'center', gap: space.sm, paddingTop: space.lg }}>
            <Avatar uri={m.profilePhotoThumbUrl} name={m.nickname} size={80} />
            <Text accessibilityRole="header" style={[type.title, { textAlign: 'center' }]}>
              {m.nickname}
            </Text>
            {m.bio ? <Text style={[type.prose, { color: color.sub, textAlign: 'center' }]}>{m.bio}</Text> : null}
          </View>
          {blocked ? <Note>차단한 회원이에요. 프로필의 차단 목록에서 풀 수 있어요.</Note> : null}
          {m.cohort || m.genres.length || m.joinedAt ? (
            <View>
              {m.cohort ? <KeyValue label="기수" value={cohortText(m.cohort)!} /> : null}
              {m.genres.length ? <KeyValue label="주 장르" value={m.genres.map((g) => GENRES[g]).join(', ')} /> : null}
              {m.joinedAt ? <KeyValue label="가입일" value={`${Number(seoulDate(m.joinedAt).slice(0, 4))}년 ${monthDay(seoulDate(m.joinedAt))}`} /> : null}
            </View>
          ) : null}
          {club ? (
            <View>
              <Section title="소속" />
              <ClubRow name={club.name} photo={club.coverPhoto?.thumbUrl} sub={memberRole(m)} />
            </View>
          ) : null}
          {mine ? null : <ReportRows icons target={{ type: 'USER', id: m.userId, clubId, author: blocked ? undefined : { userId: m.userId, name: m.nickname } }} />}
        </ScrollView>
      )}
    </Screen>
  );
}
