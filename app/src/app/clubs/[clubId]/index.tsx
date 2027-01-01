import { router, useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { ScrollView, View, useWindowDimensions } from 'react-native';
import { isWeb } from '../../../auth/tokens';
import { PhotoViewer } from '../../../PhotoPager';
import { messageOf } from '../../../api/errors';
import { loginThenReturn } from '../../../auth/returnTo';
import { useMe } from '../../../auth/session';
import { isGone } from '../../../board/labels';
import { useClub, useMyApplication } from '../../../club/api';
import { clubGenreLabels, clubPlace, REGIONS } from '../../../club/codes';
import { HeroPage } from '../../../club/HeroPage';
import { practiceLabel } from '../../../club/PracticeTimes';
import { useEventsOfClub } from '../../../event/api';
import { EventLine } from '../../../event/ExploreRow';
import { monthDay, seoulDate } from '../../../reservation/seoul';
import { ReportSheet } from '../../../report/ReportMenu';
import { ShareSheet } from '../../../share/ShareSheet';
import { ClubHead, Divider, Facts, Finished, InfoBox, LinkRow, MenuRow, StateText, wide } from '../../../ui/blocks';
import { Badge, Button, ErrorState, Header, IconButton, Loading, Note, Screen, Section, Text, goBackOr } from '../../../ui/kit';
import { color, radius, space, type } from '../../../ui/tokens';
import { PENDING_LABEL } from '../../../ui/words';

/** S-31 동아리 미리보기. 비로그인도 본다. 버튼은 내 가입 상태로 정한다. '공유'는 부원 초대 링크 겸용 (FN-63) */
export default function ClubPreviewScreen() {
  const { clubId } = useLocalSearchParams<{ clubId: string }>();
  const me = useMe();
  const club = useClub(clubId);
  const events = useEventsOfClub(clubId);
  const membership = club.data?.myMembership?.status;
  const application = useMyApplication(clubId, !!me.data && !!club.data && membership !== 'ACTIVE').data?.application;
  const [viewing, setViewing] = useState(false);
  const [reporting, setReporting] = useState(false);
  const [sharing, setSharing] = useState(false);
  const windowWidth = useWindowDimensions().width;
  const columns = isWeb && windowWidth > 1023;

  if (club.isPending) {
    return <Loading />;
  }
  if (!club.data) {
    return (
      <Screen>
        <Header title="동아리" />
        {isGone(club.error) ? (
          <Finished icon="alert" title="볼 수 없는 동아리예요" action={<Button variant="secondary" label="동아리 둘러보기" onPress={() => router.replace('/clubs')} />}>
            삭제됐거나 주소가 바뀐 동아리예요.
          </Finished>
        ) : (
          <ErrorState title="동아리를 불러오지 못했어요" message={messageOf(club.error)} onRetry={() => void club.refetch()} />
        )}
      </Screen>
    );
  }

  const c = club.data;
  const status = c.myMembership?.status;
  const pending = status === 'PENDING';
  const rejected = !pending && application?.status === 'REJECTED';
  const mine = `/clubs/${clubId}/application` as const;
  const apply = () => {
    const path = `/clubs/${clubId}/apply`;
    if (me.data) {
      router.push(path);
    } else {
      loginThenReturn(path);
    }
  };

  const genres = clubGenreLabels(c);
  const action =
        status === 'ACTIVE' ? (
          <Button label="동아리 홈으로 가기" onPress={() => router.dismissTo(`/club?clubId=${clubId}`)} />
        ) : pending ? (
          <>
            {c.myMembership?.appliedAt ? <Note>{`${monthDay(seoulDate(c.myMembership.appliedAt))} 신청, 확인 중이에요.`}</Note> : null}
            <Button variant="secondary" label="가입 신청 현황 보기" onPress={() => router.push(mine)} />
          </>
        ) : c.recruiting ? (
          <Button label={me.data ? (rejected ? '다시 신청하기' : c.joinPolicy === 'AUTO' ? '바로 가입하기' : '가입 신청하기') : '로그인하고 가입 신청하기'} onPress={apply} />
        ) : (
          <Button label="다른 동아리 찾기" onPress={() => router.push('/clubs')} />
        );

  const share = c.shareUrl ? () => setSharing(true) : undefined;
  const report = c.myMembership?.owner ? undefined : () => (me.data ? setReporting(true) : loginThenReturn(`/clubs/${clubId}`));
  const overlays = (
    <>
      {sharing && c.shareUrl ? <ShareSheet what="CLUB" title={c.name} url={c.shareUrl} onClose={() => setSharing(false)} /> : null}
      {reporting ? <ReportSheet title={c.name} target={{ type: 'CLUB', id: clubId }} onClose={() => setReporting(false)} /> : null}
      {viewing && c.coverPhoto ? <PhotoViewer photos={[c.coverPhoto]} label={`${c.name} 대표 사진`} onClose={() => setViewing(false)} /> : null}
    </>
  );
  if (!isWeb) {
    const state = status === 'ACTIVE' ? undefined : pending ? { label: PENDING_LABEL } : c.recruiting ? { label: '모집 중', tone: 'able' as const } : undefined;
    return (
      <HeroPage
        photo={c.coverPhoto?.url}
        preview={c.coverPhoto?.thumbUrl}
        name={c.name}
        sub={
          <View style={{ flexDirection: 'row', flexWrap: 'wrap', columnGap: space.sm }}>
            <Text style={[type.rowSub, { color: color.sub }]}>{`${clubPlace(c)}, 부원 ${c.memberCount}명`}</Text>
            {state ? <StateText {...state} /> : null}
          </View>
        }
        onBack={() => goBackOr('/clubs')}
        actions={[...(share ? [{ icon: 'share' as const, label: '공유', onPress: share }] : []), ...(report ? [{ icon: 'more' as const, label: '더보기', onPress: report }] : [])]}
        footer={action}
        onPhoto={() => setViewing(true)}
        onRefresh={() => void club.refetch()}
      >
        {rejected ? <LinkRow title="가입 신청이 거절됐어요" value="사유 보기" onPress={() => router.push(mine)} /> : null}
        {c.intro ? <Text style={type.body}>{c.intro}</Text> : null}
        {c.intro ? <Divider flat /> : null}
        <Facts
          items={[
            ...(c.practiceTimes?.length ? [{ label: '정기 연습', value: c.practiceTimes.map(practiceLabel).join('\n') }] : []),
            { label: '활동 지역', value: [REGIONS[c.region], c.school?.name].filter(Boolean).join(', ') },
            ...(genres.length ? [{ label: '장르', value: genres.join(', ') }] : []),
            ...(status === 'ACTIVE' ? [] : [{ label: '가입', value: !c.recruiting ? '지금은 모집하지 않아요' : c.joinPolicy === 'AUTO' ? '바로 가입' : '운영진이 확인한 뒤 가입' }]),
          ]}
        />
        {me.data || me.isPending ? null : <Note>부원, 게시판, 예약은 로그인 뒤에 볼 수 있어요.</Note>}
        {events.items.length ? <Divider /> : null}
        {events.items.length ? (
          <View>
            <Section large title="공개 행사" />
            {events.items.map((e) => (
              <EventLine key={e.eventId} event={e} place />
            ))}
          </View>
        ) : null}
        {overlays}
      </HeroPage>
    );
  }
  return (
    <Screen full footer={columns ? undefined : action}>
      <Header
        title="동아리"
        right={
          <View style={{ flexDirection: 'row' }}>
            {c.shareUrl ? <IconButton icon="share" name="공유" onPress={() => setSharing(true)} /> : null}
            {c.myMembership?.owner ? null : <IconButton icon="more" name="더보기" onPress={() => (me.data ? setReporting(true) : loginThenReturn(`/clubs/${clubId}`))} />}
          </View>
        }
      />
      <View style={wide.frame}>
        <ScrollView style={{ flex: 1 }} showsVerticalScrollIndicator={false} contentContainerStyle={[wide.content, { gap: space.lg, paddingBottom: space.xxl }]}>
          <View style={columns ? { flexDirection: 'row', alignItems: 'flex-start', gap: space.xxl } : { gap: space.lg }}>
          <View style={columns ? { flex: 1, minWidth: 0, gap: space.lg } : { gap: space.lg }}>
          <ClubHead
            name={c.name}
            sub={`${clubPlace(c)}, 부원 ${c.memberCount}명`}
            right={pending ? <Badge label={PENDING_LABEL} /> : c.recruiting ? <Badge label="모집 중" tone="applied" /> : undefined}
            photo={c.coverPhoto?.url}
            preview={c.coverPhoto?.thumbUrl}
            onPhoto={() => setViewing(true)}
          />
          {rejected ? <MenuRow last icon="alert" title="가입 신청이 거절됐어요" sub="사유와 신청 현황 보기" onPress={() => router.push(mine)} /> : null}
          {genres.length ? (
            <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: space.sm }}>
              {genres.map((g) => (
                <Badge key={g} label={g} />
              ))}
            </View>
          ) : null}
          {c.intro ? <Text style={[type.prose, { color: color.subStrong }]}>{c.intro}</Text> : null}
          <InfoBox
            items={[
              ...(c.practiceTimes?.length ? [{ label: '정기 연습', value: c.practiceTimes.map(practiceLabel).join('\n') }] : []),
              { label: '활동 지역', value: [REGIONS[c.region], c.school?.name].filter(Boolean).join(', ') },
            ]}
          />
          {me.data || me.isPending ? null : <Note>부원, 게시판, 예약은 로그인 뒤에 볼 수 있어요.</Note>}
          {events.items.length ? (
            <View>
              <Section title="공개 행사" />
              {events.items.map((e) => (
                <EventLine key={e.eventId} event={e} place plain={e.status !== 'CANCELED'} />
              ))}
            </View>
          ) : null}
          </View>
          {columns ? (
            <View style={{ width: 320, flexShrink: 0, alignSelf: 'flex-start', position: 'sticky' as 'absolute', top: space.lg, borderWidth: 1, borderColor: color.lineStrong, borderRadius: radius.xl, padding: space.xl, gap: space.md }}>
              <Section title={status === 'ACTIVE' ? '가입됨' : pending ? '승인 대기 중' : c.recruiting ? '가입 신청' : '지금은 모집하지 않아요'} />
              <Note>{status === 'ACTIVE' ? '이미 가입한 동아리예요.' : pending ? '운영진이 확인하고 있어요.' : c.recruiting ? (c.joinPolicy === 'AUTO' ? '바로 가입할 수 있어요.' : '신청하면 운영진이 확인한 뒤 알려드려요.') : '소개와 공개 행사만 볼 수 있어요.'}</Note>
              {action}
              {c.shareUrl ? <Button variant="secondary" label="공유하기" onPress={() => setSharing(true)} /> : null}
            </View>
          ) : null}
          </View>
        </ScrollView>
      </View>
      {overlays}
    </Screen>
  );
}
