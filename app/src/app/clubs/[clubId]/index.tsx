import { router, useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { PhotoViewer } from '../../../PhotoPager';
import { messageOf } from '../../../api/errors';
import { loginThenReturn } from '../../../auth/returnTo';
import { useMe } from '../../../auth/session';
import { isGone } from '../../../board/labels';
import { useClub, useMyApplication, useMyClubs } from '../../../club/api';
import { clubPlace, GENRES, REGIONS } from '../../../club/codes';
import { practiceLabel } from '../../../club/PracticeTimes';
import { useEventsOfClub } from '../../../event/api';
import { EventRow } from '../../../event/EventRow';
import { ReportSheet } from '../../../report/ReportMenu';
import { monthDay, seoulDate } from '../../../reservation/seoul';
import { shareLink } from '../../../share/shareLink';
import { ClubHead, InfoCards } from '../../../ui/blocks';
import { Badge, Button, Chip, Empty, ErrorState, Header, IconButton, Loading, Note, Row, Screen, Section, Sub, Text } from '../../../ui/kit';
import { space, type } from '../../../ui/tokens';

/** S-31 동아리 미리보기. 비로그인도 본다. 버튼은 내 가입 상태로 정한다. '공유'는 부원 초대 링크 겸용 (FN-63) */
export default function ClubPreviewScreen() {
  const { clubId } = useLocalSearchParams<{ clubId: string }>();
  const me = useMe();
  const club = useClub(clubId);
  const appliedAt = useMyClubs(!!me.data).data?.items?.find((c) => c.clubId === clubId)?.appliedAt;
  const events = useEventsOfClub(clubId);
  const membership = club.data?.myMembership?.status;
  const application = useMyApplication(clubId, !!me.data && !!club.data && membership !== 'ACTIVE').data?.application;
  const [viewing, setViewing] = useState(false);
  const [reporting, setReporting] = useState(false);

  if (club.isPending) {
    return <Loading />;
  }
  if (!club.data) {
    return (
      <Screen>
        <Header title="동아리" />
        {isGone(club.error) ? (
          <Empty title="볼 수 없는 동아리예요" action={<Button variant="secondary" label="동아리 둘러보기" onPress={() => router.replace('/clubs')} />}>
            삭제됐거나 주소가 바뀐 동아리예요.
          </Empty>
        ) : (
          <ErrorState title="동아리를 불러오지 못했어요" message={messageOf(club.error)} onRetry={() => void club.refetch()} />
        )}
      </Screen>
    );
  }

  const c = club.data;
  const status = c.myMembership?.status;
  const pending = status === 'PENDING';
  const rejected = !pending && application?.status === 'REJECTED' ? application : undefined;
  const apply = () => {
    const path = `/clubs/${clubId}/apply`;
    if (me.data) {
      router.push(path);
    } else {
      loginThenReturn(path);
    }
  };

  return (
    <Screen
      footer={
        status === 'ACTIVE' ? (
          <Button label="동아리 홈으로 가기" onPress={() => router.dismissTo(`/club?clubId=${clubId}`)} />
        ) : pending ? (
          <Button variant="secondary" label="가입 신청 현황 보기" onPress={() => router.push('/me/clubs')} />
        ) : (
          <Button label={!c.recruiting ? '모집이 마감됐어요' : me.data ? (rejected ? '다시 신청하기' : '가입 신청하기') : '로그인하고 가입 신청하기'} onPress={apply} disabled={!c.recruiting} />
        )
      }
    >
      <Header
        title="동아리"
        right={
          <View style={{ flexDirection: 'row' }}>
            {c.shareUrl ? <IconButton icon="share" name="공유" onPress={() => shareLink(c.name, c.shareUrl!)} /> : null}
            {c.myMembership?.owner ? null : <IconButton icon="more" name="더 보기" onPress={() => (me.data ? setReporting(true) : loginThenReturn(`/clubs/${clubId}`))} />}
          </View>
        }
      />
      <ScrollView showsVerticalScrollIndicator={false} contentContainerStyle={{ gap: 14, paddingBottom: space.xxl }}>
        <ClubHead
          name={c.name}
          sub={`${clubPlace(c)}, 부원 ${c.memberCount}명`}
          right={c.recruiting || pending ? undefined : <Badge label="모집 마감" />}
          photo={c.coverPhoto?.url}
          preview={c.coverPhoto?.thumbUrl}
          onPhoto={() => setViewing(true)}
        />
        {pending ? (
          <View>
            <Row title="가입 신청" sub={[appliedAt && `${monthDay(seoulDate(appliedAt))} 신청`, '운영진 확인 중'].filter(Boolean).join(', ')} right={<Badge label="승인 대기" />} />
            {application?.reason ? <Answer label="가입 이유" text={application.reason} /> : null}
            {application?.answers.map((a, i) => <Answer key={i} label={a.label} text={a.answer} />)}
            <Note>승인되면 알림으로 알려드려요. 30일 안에 처리되지 않으면 저절로 취소돼요.</Note>
          </View>
        ) : null}
        {rejected ? (
          <View>
            <Row title="가입 신청이 거절됐어요" sub={rejected.rejectedAt ? monthDay(seoulDate(rejected.rejectedAt)) : undefined} />
            {rejected.rejectReason ? <Answer label="사유" text={rejected.rejectReason} /> : null}
          </View>
        ) : null}
        {c.genres.length ? (
          <View style={{ flexDirection: 'row', flexWrap: 'wrap', columnGap: space.sm, rowGap: 6 }}>
            {c.genres.map((g) => (
              <Chip key={g} label={GENRES[g]} />
            ))}
          </View>
        ) : null}
        {c.intro ? <Note>{c.intro}</Note> : null}
        {c.recruiting || status ? null : <Note>지금은 새 부원을 받지 않아요.</Note>}
        <InfoCards
          items={[
            { icon: 'club', label: '모집 상태', value: c.recruiting ? '모집 중' : '모집 마감' },
            { icon: 'events', label: '공개 행사', value: events.items.length ? `${events.items.length}개` : '없음' },
            { icon: 'place', label: '활동 지역', value: REGIONS[c.region] },
          ]}
        />
        {c.practiceTimes.length ? (
          <View>
            <Section title="정기 연습" />
            {c.practiceTimes.map((t) => (
              <Note key={t.day + t.startsAt}>{practiceLabel(t)}</Note>
            ))}
          </View>
        ) : null}
        {me.data || me.isPending ? null : <Note>부원, 게시판, 예약은 로그인 뒤에 볼 수 있어요.</Note>}
        {events.items.length ? (
          <View>
            <Section title="공개 행사" />
            {events.items.map((e) => (
              <EventRow key={e.eventId} event={e} date={seoulDate(e.startsAt)} />
            ))}
          </View>
        ) : null}
      </ScrollView>
      {reporting ? <ReportSheet title={c.name} target={{ type: 'CLUB', id: clubId }} onClose={() => setReporting(false)} /> : null}
      {viewing && c.coverPhoto ? <PhotoViewer photos={[c.coverPhoto]} label={`${c.name} 대표 사진`} onClose={() => setViewing(false)} /> : null}
    </Screen>
  );
}

/** 내가 낸 답 · 거절 사유 한 토막 */
function Answer({ label, text }: { label: string; text: string }) {
  return (
    <View style={{ gap: space.xs, paddingBottom: space.md }}>
      <Sub>{label}</Sub>
      <Text style={type.prose}>{text}</Text>
    </View>
  );
}
