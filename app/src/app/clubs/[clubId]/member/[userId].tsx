import { router, useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { useMe } from '../../../../auth/session';
import { useMembers } from '../../../../club/api';
import { GENRES } from '../../../../club/codes';
import { cohortText, memberRole } from '../../../../club/members';
import { useBlocks } from '../../../../report/api';
import { ReportSheet } from '../../../../report/ReportMenu';
import { monthDay, seoulDate } from '../../../../reservation/seoul';
import { Avatar, Button, Empty, ErrorState, Header, IconButton, InfoRow, Loading, Note, Screen, Sub, Title } from '../../../../ui/kit';
import { space } from '../../../../ui/tokens';

/** 부원 프로필. 같은 동아리 부원끼리 본다. 부원 목록 응답으로 그린다 */
export default function MemberProfile() {
  const { clubId, userId } = useLocalSearchParams<{ clubId: string; userId: string }>();
  const me = useMe();
  const members = useMembers(clubId);
  const blocked = useBlocks().data?.items.some((b) => b.userId === userId);
  const [reporting, setReporting] = useState(false);
  if (members.isPending || me.isPending) return <Loading />;
  const m = members.data?.items?.find((x) => x.userId === userId);
  const mine = userId === me.data?.publicId;
  return (
    <Screen footer={m && mine ? <Button variant="secondary" label="동아리 프로필 고치기" onPress={() => router.push(`/clubs/${clubId}/me`)} /> : undefined}>
      <Header title="부원" right={m && !mine ? <IconButton icon="more" name="더 보기" onPress={() => setReporting(true)} /> : undefined} />
      {!members.data ? (
        <ErrorState message={messageOf(members.error)} onRetry={() => void members.refetch()} />
      ) : !m ? (
        <Empty title="이 부원이 없어요">동아리를 나갔을 수 있어요.</Empty>
      ) : (
        <ScrollView contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}>
          <View style={{ alignSelf: 'center', paddingTop: space.sm, paddingBottom: space.md }}>
            <Avatar uri={m.profilePhotoThumbUrl} name={m.nickname} size={96} />
          </View>
          <View style={{ gap: space.sm }}>
            <Title>{m.nickname}</Title>
            {m.bio ? <Sub>{m.bio}</Sub> : null}
          </View>
          {blocked ? <Note>차단한 회원이에요. 프로필의 차단 목록에서 풀 수 있어요.</Note> : null}
          <View>
            <InfoRow label="역할" value={memberRole(m)} />
            {m.cohort ? <InfoRow label="기수" value={cohortText(m.cohort)} /> : null}
            {m.genres.length ? <InfoRow label="주 장르" value={m.genres.map((g) => GENRES[g]).join(', ')} /> : null}
            {m.joinedAt ? <InfoRow label="가입일" value={`${Number(seoulDate(m.joinedAt).slice(0, 4))}년 ${monthDay(seoulDate(m.joinedAt))}`} /> : null}
          </View>
        </ScrollView>
      )}
      {m && reporting ? <ReportSheet title={m.nickname} target={{ type: 'USER', id: m.userId, clubId, author: blocked ? undefined : { userId: m.userId, name: m.nickname } }} onClose={() => setReporting(false)} /> : null}
    </Screen>
  );
}
